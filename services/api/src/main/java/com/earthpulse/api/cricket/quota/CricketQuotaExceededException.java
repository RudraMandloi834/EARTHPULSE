package com.earthpulse.api.cricket.quota;

import com.earthpulse.api.cricket.exception.CricketProviderException;
import com.earthpulse.api.cricket.model.CricketProvider;

/**
 * Raised locally when a conservative daily request budget is exhausted. It is
 * a provider exception so existing stale/degraded fallbacks handle it exactly
 * like an upstream quota response, without ever calling the provider.
 */
public class CricketQuotaExceededException extends CricketProviderException {

    public CricketQuotaExceededException(CricketProvider provider) {
        super(provider.name() + " daily request budget exhausted",
                provider.name(), null, 429);
    }
}
