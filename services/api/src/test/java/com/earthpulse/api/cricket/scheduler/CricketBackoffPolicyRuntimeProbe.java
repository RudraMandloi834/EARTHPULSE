package com.earthpulse.api.cricket.scheduler;

/**
 * Child-JVM probe launched by {@link CricketBackoffPolicyTest} with
 * {@code --limit-modules java.base}. That module set has no
 * {@code L32X64MixRandom} implementation (the Render production failure), so
 * constructing the policy here proves it no longer depends on
 * {@code RandomGenerator.getDefault()}.
 */
final class CricketBackoffPolicyRuntimeProbe {

    private CricketBackoffPolicyRuntimeProbe() {
    }

    public static void main(String[] args) {
        CricketBackoffPolicy policy = new CricketBackoffPolicy(10_000, 20_000, 0, 0.20);
        for (int i = 0; i < 200; i++) {
            long ms = policy.nextDelay(1, false).toMillis();
            if (ms < 8_000 || ms > 12_000) {
                throw new AssertionError("Jitter out of bounds: " + ms);
            }
        }
        System.out.println("OK");
    }
}
