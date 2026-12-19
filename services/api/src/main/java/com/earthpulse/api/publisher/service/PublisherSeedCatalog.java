package com.earthpulse.api.publisher.service;

import com.earthpulse.api.publisher.model.AccessMethod;
import com.earthpulse.api.publisher.model.CoverageScope;
import com.earthpulse.api.publisher.model.PublisherType;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Curated discovery seed catalogue of Indian and International news candidate publishers.
 * Used for bootstrapping the registry with canonical domains, metadata, and known official feed endpoints.
 * All seeds undergo automated policy and health verification before activation.
 */
@Component
public class PublisherSeedCatalog {

    public record SeedSource(
            String name,
            AccessMethod type,
            String url,
            String category
    ) {}

    public record SeedPublisher(
            String name,
            String canonicalDomain,
            String websiteUrl,
            String country,
            String countryCode,
            String region,
            String language,
            PublisherType publisherType,
            CoverageScope coverageScope,
            String topicCategories,
            List<SeedSource> sources
    ) {}

    public List<SeedPublisher> getCuratedSeeds() {
        return List.of(
                // ==========================================
                // 1. INDIA REGIONAL & NATIONAL CANDIDATES
                // ==========================================
                new SeedPublisher(
                        "The Hindu",
                        "thehindu.com",
                        "https://www.thehindu.com",
                        "India",
                        "IN",
                        "National",
                        "en",
                        PublisherType.NATIONAL_NEWSPAPER,
                        CoverageScope.NATIONAL,
                        "National, Politics, Business, International",
                        List.of(
                                new SeedSource("National News", AccessMethod.RSS, "https://www.thehindu.com/news/national/feeder/default.rss", "National"),
                                new SeedSource("International", AccessMethod.RSS, "https://www.thehindu.com/news/international/feeder/default.rss", "International"),
                                new SeedSource("Business", AccessMethod.RSS, "https://www.thehindu.com/business/feeder/default.rss", "Business"),
                                new SeedSource("The Hindu Sport", AccessMethod.RSS, "https://www.thehindu.com/sport/feeder/default.rss", "Sports"),
                                new SeedSource("The Hindu Cricket", AccessMethod.RSS, "https://www.thehindu.com/sport/cricket/feeder/default.rss", "Sports")
                        )
                ),
                new SeedPublisher(
                        "NDTV News",
                        "ndtv.com",
                        "https://www.ndtv.com",
                        "India",
                        "IN",
                        "National",
                        "en",
                        PublisherType.BROADCASTER,
                        CoverageScope.NATIONAL,
                        "Top Stories, India, World, Technology",
                        List.of(
                                new SeedSource("Top Stories", AccessMethod.RSS, "https://feeds.feedburner.com/ndtvnews-top-stories", "Top Stories"),
                                new SeedSource("India News", AccessMethod.RSS, "https://feeds.feedburner.com/ndtvnews-india-news", "National"),
                                new SeedSource("World News", AccessMethod.RSS, "https://feeds.feedburner.com/ndtvnews-world-news", "International")
                        )
                ),
                new SeedPublisher(
                        "India Today",
                        "indiatoday.in",
                        "https://www.indiatoday.in",
                        "India",
                        "IN",
                        "National",
                        "en",
                        PublisherType.NATIONAL_NEWSPAPER,
                        CoverageScope.NATIONAL,
                        "India, World, Technology, Business",
                        List.of(
                                new SeedSource("India Today Top Stories", AccessMethod.RSS, "https://www.indiatoday.in/rss/home", "Top Stories"),
                                new SeedSource("India News", AccessMethod.RSS, "https://www.indiatoday.in/rss/1206584", "National")
                        )
                ),
                new SeedPublisher(
                        "Business Standard",
                        "business-standard.com",
                        "https://www.business-standard.com",
                        "India",
                        "IN",
                        "National",
                        "en",
                        PublisherType.FINANCIAL,
                        CoverageScope.NATIONAL,
                        "Finance, Economy, Markets, Companies",
                        List.of(
                                new SeedSource("Economy & Policy", AccessMethod.RSS, "https://www.business-standard.com/rss/economy-policy-102.rss", "Economy"),
                                new SeedSource("Finance News", AccessMethod.RSS, "https://www.business-standard.com/rss/finance-103.rss", "Finance")
                        )
                ),
                new SeedPublisher(
                        "News18",
                        "news18.com",
                        "https://www.news18.com",
                        "India",
                        "IN",
                        "National",
                        "en",
                        PublisherType.DIGITAL_NATIVE,
                        CoverageScope.NATIONAL,
                        "India, Politics, World, Tech",
                        List.of(
                                new SeedSource("News18 Top Stories", AccessMethod.RSS, "https://www.news18.com/commonfeeds/v1/eng/rss/india.xml", "National")
                        )
                ),
                new SeedPublisher(
                        "Firstpost",
                        "firstpost.com",
                        "https://www.firstpost.com",
                        "India",
                        "IN",
                        "National",
                        "en",
                        PublisherType.DIGITAL_NATIVE,
                        CoverageScope.NATIONAL,
                        "Politics, World, Opinion",
                        List.of(
                                new SeedSource("Firstpost RSS", AccessMethod.RSS, "https://www.firstpost.com/commonfeeds/v1/eng/rss/firstpost.xml", "General")
                        )
                ),
                new SeedPublisher(
                        "Scroll.in",
                        "scroll.in",
                        "https://scroll.in",
                        "India",
                        "IN",
                        "National",
                        "en",
                        PublisherType.DIGITAL_NATIVE,
                        CoverageScope.NATIONAL,
                        "Politics, Environment, Society",
                        List.of(
                                new SeedSource("Scroll Feeds", AccessMethod.RSS, "https://feeds.feedburner.com/ScrollinArticles.rss", "General")
                        )
                ),
                new SeedPublisher(
                        "Onmanorama",
                        "onmanorama.com",
                        "https://www.onmanorama.com",
                        "India",
                        "IN",
                        "Kerala",
                        "en",
                        PublisherType.REGIONAL_PRESS,
                        CoverageScope.REGIONAL,
                        "Kerala, National, Regional News",
                        List.of(
                                new SeedSource("Onmanorama News", AccessMethod.RSS, "https://www.onmanorama.com/news.rss", "Regional")
                        )
                ),
                new SeedPublisher(
                        "The Better India",
                        "thebetterindia.com",
                        "https://www.thebetterindia.com",
                        "India",
                        "IN",
                        "National",
                        "en",
                        PublisherType.DIGITAL_NATIVE,
                        CoverageScope.NATIONAL,
                        "Environment, Innovation, Society",
                        List.of(
                                new SeedSource("The Better India Feed", AccessMethod.RSS, "https://thebetterindia.com/rss", "Environment")
                        )
                ),
                new SeedPublisher(
                        "ABP Live",
                        "abplive.com",
                        "https://news.abplive.com",
                        "India",
                        "IN",
                        "National",
                        "en",
                        PublisherType.BROADCASTER,
                        CoverageScope.NATIONAL,
                        "India, World, Sports",
                        List.of(
                                new SeedSource("ABP Live India", AccessMethod.RSS, "https://news.abplive.com/home/feed", "National"),
                                new SeedSource("ABP Live Sports", AccessMethod.RSS, "https://news.abplive.com/sports/feed", "Sports")
                        )
                ),
                new SeedPublisher(
                        "Deccan Herald",
                        "deccanherald.com",
                        "https://www.deccanherald.com",
                        "India",
                        "IN",
                        "Karnataka / South",
                        "en",
                        PublisherType.REGIONAL_PRESS,
                        CoverageScope.REGIONAL,
                        "Bangalore, South India, National",
                        List.of(
                                new SeedSource("Deccan Herald Top Stories", AccessMethod.RSS, "https://www.deccanherald.com/stories.rss", "Regional")
                        )
                ),
                new SeedPublisher(
                        "The Indian Express",
                        "indianexpress.com",
                        "https://indianexpress.com",
                        "India",
                        "IN",
                        "National",
                        "en",
                        PublisherType.NATIONAL_NEWSPAPER,
                        CoverageScope.NATIONAL,
                        "India, Politics, World, Business, Explained",
                        List.of(
                                new SeedSource("Indian Express Top Feed", AccessMethod.RSS, "https://indianexpress.com/feed/", "Top Stories"),
                                new SeedSource("Indian Express India", AccessMethod.RSS, "https://indianexpress.com/section/india/feed/", "National"),
                                new SeedSource("Indian Express World", AccessMethod.RSS, "https://indianexpress.com/section/world/feed/", "International"),
                                new SeedSource("Indian Express Sports", AccessMethod.RSS, "https://indianexpress.com/section/sports/feed/", "Sports")
                        )
                ),
                new SeedPublisher(
                        "Hindustan Times",
                        "hindustantimes.com",
                        "https://www.hindustantimes.com",
                        "India",
                        "IN",
                        "National",
                        "en",
                        PublisherType.NATIONAL_NEWSPAPER,
                        CoverageScope.NATIONAL,
                        "India, World, Economy, Cities",
                        List.of(
                                new SeedSource("HT India News", AccessMethod.RSS, "https://www.hindustantimes.com/feeds/rss/india-news/rssfeed.xml", "National"),
                                new SeedSource("HT World News", AccessMethod.RSS, "https://www.hindustantimes.com/feeds/rss/world-news/rssfeed.xml", "International"),
                                new SeedSource("HT Sports", AccessMethod.RSS, "https://www.hindustantimes.com/feeds/rss/sports/rssfeed.xml", "Sports")
                        )
                ),
                new SeedPublisher(
                        "Times of India",
                        "timesofindia.indiatimes.com",
                        "https://timesofindia.indiatimes.com",
                        "India",
                        "IN",
                        "National",
                        "en",
                        PublisherType.NATIONAL_NEWSPAPER,
                        CoverageScope.NATIONAL,
                        "India, Top Stories, World, Business",
                        List.of(
                                new SeedSource("TOI Top Stories", AccessMethod.RSS, "https://timesofindia.indiatimes.com/rssfeedstopstories.cms", "Top Stories"),
                                new SeedSource("TOI India News", AccessMethod.RSS, "https://timesofindia.indiatimes.com/rssfeeds/-2128936835.cms", "National"),
                                new SeedSource("TOI World News", AccessMethod.RSS, "https://timesofindia.indiatimes.com/rssfeeds/296589292.cms", "International"),
                                new SeedSource("TOI Sports", AccessMethod.RSS, "https://timesofindia.indiatimes.com/rssfeeds/4719148.cms", "Sports")
                        )
                ),

                // ==========================================
                // 2. INTERNATIONAL CANDIDATES
                // ==========================================
                new SeedPublisher(
                        "BBC News",
                        "bbc.com",
                        "https://www.bbc.com/news",
                        "United Kingdom",
                        "GB",
                        "Global",
                        "en",
                        PublisherType.BROADCASTER,
                        CoverageScope.GLOBAL,
                        "World, Technology, Business, Science",
                        List.of(
                                new SeedSource("BBC World", AccessMethod.RSS, "https://feeds.bbci.co.uk/news/world/rss.xml", "World"),
                                new SeedSource("BBC Science & Environment", AccessMethod.RSS, "https://feeds.bbci.co.uk/news/science_and_environment/rss.xml", "Science"),
                                new SeedSource("BBC Technology", AccessMethod.RSS, "https://feeds.bbci.co.uk/news/technology/rss.xml", "Technology"),
                                new SeedSource("BBC Sport", AccessMethod.RSS, "https://feeds.bbci.co.uk/sport/rss.xml", "Sports"),
                                new SeedSource("BBC Sport Football", AccessMethod.RSS, "https://feeds.bbci.co.uk/sport/football/rss.xml", "Sports"),
                                new SeedSource("BBC Sport Cricket", AccessMethod.RSS, "https://feeds.bbci.co.uk/sport/cricket/rss.xml", "Sports"),
                                new SeedSource("BBC Sport Tennis", AccessMethod.RSS, "https://feeds.bbci.co.uk/sport/tennis/rss.xml", "Sports"),
                                new SeedSource("BBC Sport Formula 1", AccessMethod.RSS, "https://feeds.bbci.co.uk/sport/formula1/rss.xml", "Sports"),
                                new SeedSource("BBC Sport Athletics", AccessMethod.RSS, "https://feeds.bbci.co.uk/sport/athletics/rss.xml", "Sports")
                        )
                ),
                new SeedPublisher(
                        "Al Jazeera English",
                        "aljazeera.com",
                        "https://www.aljazeera.com",
                        "Qatar",
                        "QA",
                        "Middle East / Global",
                        "en",
                        PublisherType.BROADCASTER,
                        CoverageScope.GLOBAL,
                        "World, Geopolitics, Middle East, Economy",
                        List.of(
                                new SeedSource("Al Jazeera All News", AccessMethod.RSS, "https://www.aljazeera.com/xml/rss/all.xml", "World")
                        )
                ),
                new SeedPublisher(
                        "Deutsche Welle",
                        "dw.com",
                        "https://www.dw.com",
                        "Germany",
                        "DE",
                        "Europe / Global",
                        "en",
                        PublisherType.BROADCASTER,
                        CoverageScope.GLOBAL,
                        "Europe, World, Environment",
                        List.of(
                                new SeedSource("DW World News", AccessMethod.RSS, "https://rss.dw.com/rdf/rss-en-all", "World"),
                                new SeedSource("DW Sports", AccessMethod.RSS, "https://rss.dw.com/rdf/rss-en-sports", "Sports")
                        )
                ),
                new SeedPublisher(
                        "France 24",
                        "france24.com",
                        "https://www.france24.com/en",
                        "France",
                        "FR",
                        "Europe / Global",
                        "en",
                        PublisherType.BROADCASTER,
                        CoverageScope.GLOBAL,
                        "World, France, Africa, Europe",
                        List.of(
                                new SeedSource("France 24 English", AccessMethod.RSS, "https://www.france24.com/en/rss", "World"),
                                new SeedSource("France 24 Sport", AccessMethod.RSS, "https://www.france24.com/en/sport/rss", "Sports")
                        )
                ),
                new SeedPublisher(
                        "The Guardian",
                        "theguardian.com",
                        "https://www.theguardian.com",
                        "United Kingdom",
                        "GB",
                        "Global",
                        "en",
                        PublisherType.NATIONAL_NEWSPAPER,
                        CoverageScope.GLOBAL,
                        "World, Environment, Science, Technology",
                        List.of(
                                new SeedSource("Guardian World News", AccessMethod.RSS, "https://www.theguardian.com/world/rss", "World"),
                                new SeedSource("Guardian Environment", AccessMethod.RSS, "https://www.theguardian.com/uk/environment/rss", "Environment"),
                                new SeedSource("Guardian Sport", AccessMethod.RSS, "https://www.theguardian.com/uk/sport/rss", "Sports"),
                                new SeedSource("Guardian Football", AccessMethod.RSS, "https://www.theguardian.com/football/rss", "Sports"),
                                new SeedSource("Guardian Cricket", AccessMethod.RSS, "https://www.theguardian.com/sport/cricket/rss", "Sports"),
                                new SeedSource("Guardian Tennis", AccessMethod.RSS, "https://www.theguardian.com/sport/tennis/rss", "Sports"),
                                new SeedSource("Guardian Formula One", AccessMethod.RSS, "https://www.theguardian.com/sport/formulaone/rss", "Sports"),
                                new SeedSource("Guardian Athletics", AccessMethod.RSS, "https://www.theguardian.com/sport/athletics/rss", "Sports"),
                                new SeedSource("Guardian Basketball", AccessMethod.RSS, "https://www.theguardian.com/sport/basketball/rss", "Sports"),
                                new SeedSource("Guardian Hockey", AccessMethod.RSS, "https://www.theguardian.com/sport/hockey/rss", "Sports")
                        )
                ),
                new SeedPublisher(
                        "Sky News",
                        "news.sky.com",
                        "https://news.sky.com",
                        "United Kingdom",
                        "GB",
                        "Europe / Global",
                        "en",
                        PublisherType.BROADCASTER,
                        CoverageScope.GLOBAL,
                        "UK, World, Climate",
                        List.of(
                                new SeedSource("Sky News World", AccessMethod.RSS, "https://feeds.skynews.com/feeds/rss/world.xml", "World")
                        )
                ),
                new SeedPublisher(
                        "NPR News",
                        "npr.org",
                        "https://www.npr.org",
                        "United States",
                        "US",
                        "Americas / Global",
                        "en",
                        PublisherType.BROADCASTER,
                        CoverageScope.GLOBAL,
                        "World, US, Science, Health",
                        List.of(
                                new SeedSource("NPR News Feed", AccessMethod.RSS, "https://feeds.npr.org/1001/rss.xml", "World")
                        )
                ),
                new SeedPublisher(
                        "CBC News",
                        "cbc.ca",
                        "https://www.cbc.ca/news",
                        "Canada",
                        "CA",
                        "North America",
                        "en",
                        PublisherType.BROADCASTER,
                        CoverageScope.NATIONAL,
                        "Canada, World, Technology",
                        List.of(
                                new SeedSource("CBC World News", AccessMethod.RSS, "https://www.cbc.ca/cmlink/rss-world", "World")
                        )
                ),
                new SeedPublisher(
                        "Euronews",
                        "euronews.com",
                        "https://www.euronews.com",
                        "France",
                        "FR",
                        "Europe",
                        "en",
                        PublisherType.BROADCASTER,
                        CoverageScope.REGIONAL,
                        "Europe, Green, Business",
                        List.of(
                                new SeedSource("Euronews English", AccessMethod.RSS, "https://www.euronews.com/rss?format=mrss&level=theme&name=news", "Europe"),
                                new SeedSource("Euronews Sport", AccessMethod.RSS, "https://www.euronews.com/rss?level=theme&name=sport", "Sports")
                        )
                ),
                new SeedPublisher(
                        "South China Morning Post",
                        "scmp.com",
                        "https://www.scmp.com",
                        "Hong Kong",
                        "HK",
                        "Asia-Pacific",
                        "en",
                        PublisherType.REGIONAL_PRESS,
                        CoverageScope.REGIONAL,
                        "Asia, China, Business",
                        List.of(
                                new SeedSource("SCMP Asia News", AccessMethod.RSS, "https://www.scmp.com/rss/91/feed/", "Asia")
                        )
                ),

                // ==========================================
                // OFFICIAL SPORTS FEDERATION / LEAGUE NEWSROOM
                // ==========================================
                new SeedPublisher(
                        "Formula 1",
                        "formula1.com",
                        "https://www.formula1.com",
                        "United Kingdom",
                        "GB",
                        "Global",
                        "en",
                        PublisherType.BROADCASTER,
                        CoverageScope.GLOBAL,
                        "Formula 1, Motorsport",
                        List.of(
                                new SeedSource("Formula 1 Official Latest", AccessMethod.RSS, "https://www.formula1.com/en/latest/all.xml", "Sports")
                        )
                )
        );
    }
}
