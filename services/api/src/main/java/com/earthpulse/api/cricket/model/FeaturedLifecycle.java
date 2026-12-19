package com.earthpulse.api.cricket.model;

/**
 * Verified lifecycle state of the featured match, derived exclusively from the
 * persisted match status and the canonical scheduled timestamp.
 *
 * <p>A countdown reaching zero never implies {@link #LIVE_NOW}: only a verified
 * active backend status does. Uncertain states degrade honestly to
 * {@link #AWAITING_CONFIRMATION} instead of inventing live play.</p>
 */
public enum FeaturedLifecycle {
    /** Verified scheduled match with more than the starting-soon window remaining. */
    UPCOMING,
    /** Verified scheduled match starting within the starting-soon window. */
    STARTING_SOON,
    /**
     * Start time passed but the backend still reports {@code SCHEDULED} within the
     * platform's overdue grace window. The match is genuinely next, but live play
     * is not yet verified, so no countdown-to-zero claim is made.
     */
    AWAITING_CONFIRMATION,
    /** Verified active play (LIVE / INNINGS_BREAK / DELAYED / INTERRUPTED / STUMPS). */
    LIVE_NOW
}
