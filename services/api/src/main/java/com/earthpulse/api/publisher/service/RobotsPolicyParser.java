package com.earthpulse.api.publisher.service;

import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.*;

/**
 * Parser and evaluator for robots.txt policies following standard crawler robot exclusion protocol.
 * Evaluates path access rules, user-agent directives, and anti-automation signals.
 */
@Component
public class RobotsPolicyParser {

    public record RobotsRule(String pathPrefix, boolean isAllow) {}

    public record RobotsGroup(
            Set<String> userAgents,
            List<RobotsRule> rules,
            Integer crawlDelaySeconds
    ) {}

    public record RobotsEvaluationResult(
            boolean pathAllowed,
            boolean broadAntiAutomationDetected,
            String matchedUserAgent,
            String matchingRule,
            Integer crawlDelaySeconds,
            List<String> allDisallowedPaths
    ) {}

    /**
     * Parses raw robots.txt content into structured rule groups.
     */
    public List<RobotsGroup> parse(String content) {
        if (content == null || content.isBlank()) {
            return Collections.emptyList();
        }

        List<RobotsGroup> groups = new ArrayList<>();
        Set<String> currentUserAgents = new HashSet<>();
        List<RobotsRule> currentRules = new ArrayList<>();
        Integer currentCrawlDelay = null;

        String[] lines = content.split("\\r?\\n");
        for (String rawLine : lines) {
            String line = rawLine.trim();

            // Strip comments
            int commentIdx = line.indexOf('#');
            if (commentIdx >= 0) {
                line = line.substring(0, commentIdx).trim();
            }

            if (line.isEmpty()) {
                if (!currentUserAgents.isEmpty() && !currentRules.isEmpty()) {
                    groups.add(new RobotsGroup(new HashSet<>(currentUserAgents), new ArrayList<>(currentRules), currentCrawlDelay));
                    currentUserAgents.clear();
                    currentRules.clear();
                    currentCrawlDelay = null;
                }
                continue;
            }

            int colonIdx = line.indexOf(':');
            if (colonIdx <= 0) continue;

            String directive = line.substring(0, colonIdx).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colonIdx + 1).trim();

            switch (directive) {
                case "user-agent" -> {
                    currentUserAgents.add(value.toLowerCase(Locale.ROOT));
                }
                case "disallow" -> {
                    if (!value.isEmpty()) {
                        currentRules.add(new RobotsRule(value, false));
                    } else {
                        // "Disallow:" with empty value means allow everything
                        currentRules.add(new RobotsRule("/", true));
                    }
                }
                case "allow" -> {
                    if (!value.isEmpty()) {
                        currentRules.add(new RobotsRule(value, true));
                    }
                }
                case "crawl-delay" -> {
                    try {
                        currentCrawlDelay = Integer.parseInt(value);
                    } catch (NumberFormatException ignored) {}
                }
            }
        }

        if (!currentUserAgents.isEmpty() && (!currentRules.isEmpty() || currentCrawlDelay != null)) {
            groups.add(new RobotsGroup(currentUserAgents, currentRules, currentCrawlDelay));
        }

        return groups;
    }

    /**
     * Evaluates whether a specific URL or path is allowed according to the parsed robots groups.
     */
    public RobotsEvaluationResult evaluate(List<RobotsGroup> groups, String targetUrlOrPath, String botUserAgent) {
        if (groups == null || groups.isEmpty()) {
            return new RobotsEvaluationResult(true, false, "*", null, null, Collections.emptyList());
        }

        String path = extractPath(targetUrlOrPath);
        String targetBot = botUserAgent != null ? botUserAgent.toLowerCase(Locale.ROOT) : "earthpulsebot";

        // Find the most specific group: exact bot match first, then fallback to "*"
        RobotsGroup matchedGroup = null;
        String matchedAgent = "*";

        for (RobotsGroup g : groups) {
            for (String ua : g.userAgents()) {
                if (targetBot.contains(ua) || ua.contains(targetBot)) {
                    matchedGroup = g;
                    matchedAgent = ua;
                    break;
                }
            }
            if (matchedGroup != null) break;
        }

        if (matchedGroup == null) {
            for (RobotsGroup g : groups) {
                if (g.userAgents().contains("*")) {
                    matchedGroup = g;
                    matchedAgent = "*";
                    break;
                }
            }
        }

        List<String> allDisallowed = new ArrayList<>();
        boolean broadAntiAutomation = false;

        // Collect all disallowed rules for auditing
        if (matchedGroup != null) {
            for (RobotsRule r : matchedGroup.rules()) {
                if (!r.isAllow()) {
                    allDisallowed.add(r.pathPrefix());
                    if ("/".equals(r.pathPrefix())) {
                        broadAntiAutomation = true;
                    }
                }
            }
        }

        if (matchedGroup == null || matchedGroup.rules().isEmpty()) {
            return new RobotsEvaluationResult(true, broadAntiAutomation, matchedAgent, null, null, allDisallowed);
        }

        // Longest matching prefix rule takes precedence
        RobotsRule bestMatch = null;
        for (RobotsRule rule : matchedGroup.rules()) {
            if (pathMatches(path, rule.pathPrefix())) {
                if (bestMatch == null || rule.pathPrefix().length() > bestMatch.pathPrefix().length()) {
                    bestMatch = rule;
                }
            }
        }

        boolean allowed = bestMatch == null || bestMatch.isAllow();
        String matchingRule = bestMatch != null ? (bestMatch.isAllow() ? "Allow: " : "Disallow: ") + bestMatch.pathPrefix() : null;

        return new RobotsEvaluationResult(
                allowed,
                broadAntiAutomation,
                matchedAgent,
                matchingRule,
                matchedGroup.crawlDelaySeconds(),
                allDisallowed
        );
    }

    private boolean pathMatches(String path, String pattern) {
        if (pattern == null || pattern.isEmpty()) return false;
        if ("/".equals(pattern)) return true;

        // Simple wildcard and prefix support
        if (pattern.endsWith("*")) {
            String prefix = pattern.substring(0, pattern.length() - 1);
            return path.startsWith(prefix);
        }
        return path.startsWith(pattern);
    }

    private String extractPath(String urlOrPath) {
        if (urlOrPath == null || urlOrPath.isBlank()) return "/";
        if (urlOrPath.startsWith("/")) return urlOrPath;
        try {
            URI uri = URI.create(urlOrPath);
            String p = uri.getPath();
            return (p == null || p.isBlank()) ? "/" : p;
        } catch (Exception e) {
            return urlOrPath;
        }
    }
}
