package com.earthpulse.api.publisher;

import com.earthpulse.api.publisher.PublisherRegistryProperties;
import com.earthpulse.api.publisher.service.SafeUrlValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SafeUrlValidatorTest {

    private SafeUrlValidator validator;

    @BeforeEach
    void setUp() {
        validator = new SafeUrlValidator();
    }

    @Test
    @DisplayName("Valid standard public HTTPS and HTTP URLs are accepted and canonicalized")
    void shouldAcceptValidPublicUrls() {
        SafeUrlValidator.UrlValidationResult res1 = validator.validateAndNormalize("https://www.thehindu.com/news/feeder/default.rss");
        assertThat(res1.valid()).isTrue();
        assertThat(res1.canonicalDomain()).isEqualTo("thehindu.com");
        assertThat(res1.normalizedUrl()).isEqualTo("https://www.thehindu.com/news/feeder/default.rss");

        SafeUrlValidator.UrlValidationResult res2 = validator.validateAndNormalize("bbc.com");
        assertThat(res2.valid()).isTrue();
        assertThat(res2.canonicalDomain()).isEqualTo("bbc.com");
        assertThat(res2.normalizedUrl()).isEqualTo("https://bbc.com");
    }

    @Test
    @DisplayName("Blocks SSRF targets: loopback 127.0.0.1 and localhost")
    void shouldBlockLoopbackAddresses() {
        SafeUrlValidator.UrlValidationResult res1 = validator.validateAndNormalize("http://127.0.0.1/admin");
        assertThat(res1.valid()).isFalse();
        assertThat(res1.failureReason()).contains("restricted/private IP address");

        SafeUrlValidator.UrlValidationResult res2 = validator.validateAndNormalize("http://localhost:8080/metrics");
        assertThat(res2.valid()).isFalse();
        assertThat(res2.failureReason()).contains("Host is blocked for security");
    }

    @Test
    @DisplayName("Blocks SSRF targets: AWS/GCP cloud metadata IP 169.254.169.254")
    void shouldBlockCloudMetadata() {
        SafeUrlValidator.UrlValidationResult res = validator.validateAndNormalize("http://169.254.169.254/latest/meta-data/");
        assertThat(res.valid()).isFalse();
        assertThat(res.failureReason()).contains("Host is blocked for security");
    }

    @Test
    @DisplayName("Blocks SSRF targets: private IPv4 addresses (RFC 1918)")
    void shouldBlockPrivateIpv4() {
        SafeUrlValidator.UrlValidationResult res1 = validator.validateAndNormalize("http://10.0.0.1/internal");
        assertThat(res1.valid()).isFalse();
        assertThat(res1.failureReason()).contains("restricted/private IP address");

        SafeUrlValidator.UrlValidationResult res2 = validator.validateAndNormalize("http://192.168.1.100:9090");
        assertThat(res2.valid()).isFalse();
        assertThat(res2.failureReason()).contains("restricted/private IP address");

        SafeUrlValidator.UrlValidationResult res3 = validator.validateAndNormalize("http://172.16.0.5");
        assertThat(res3.valid()).isFalse();
        assertThat(res3.failureReason()).contains("restricted/private IP address");
    }

    @Test
    @DisplayName("Blocks unsupported schemes (file, ftp, javascript)")
    void shouldBlockUnsupportedSchemes() {
        SafeUrlValidator.UrlValidationResult res1 = validator.validateAndNormalize("file:///etc/passwd");
        assertThat(res1.valid()).isFalse();
        assertThat(res1.failureReason()).contains("Prohibited protocol scheme");

        SafeUrlValidator.UrlValidationResult res2 = validator.validateAndNormalize("ftp://ftp.example.com/feed");
        assertThat(res2.valid()).isFalse();
        assertThat(res2.failureReason()).contains("Prohibited protocol scheme");
    }

    @Test
    @DisplayName("Blocks embedded user credentials (user:password@host)")
    void shouldBlockEmbeddedCredentials() {
        SafeUrlValidator.UrlValidationResult res = validator.validateAndNormalize("https://admin:secret@example.com/rss");
        assertThat(res.valid()).isFalse();
        assertThat(res.failureReason()).contains("credentials in URL are prohibited");
    }

    @Test
    @DisplayName("Canonical domain extraction strips www and lowercases")
    void shouldExtractCanonicalDomain() {
        assertThat(validator.extractCanonicalDomain("https://WWW.BBC.CO.UK/news")).isEqualTo("bbc.co.uk");
        assertThat(validator.extractCanonicalDomain("https://indianexpress.com:443/feed")).isEqualTo("indianexpress.com");
    }
}
