from crawler.pipelines.deduplication_pipeline import (
    compute_content_fingerprint,
    normalize_url,
    sha256_hex,
)


def test_normalize_url_strips_marketing_params():
    raw = "https://WWW.TheHindu.com/news/national/article123.ece?utm_source=twitter&utm_medium=social&utm_campaign=breaking#comments"
    normalized = normalize_url(raw)
    assert normalized == "https://thehindu.com/news/national/article123.ece"


def test_normalize_url_sorts_params_and_removes_fragment():
    raw = "https://example.com/item?z=last&a=first&fbclid=12345&b=middle#section1"
    normalized = normalize_url(raw)
    assert normalized == "https://example.com/item?a=first&b=middle&z=last"


def test_deterministic_sha256_and_fingerprint_parity():
    url1 = "https://thehindu.com/news/national/article123.ece?utm_source=rss"
    url2 = "https://THEHINDU.COM/news/national/article123.ece?utm_medium=feed"

    clean1 = normalize_url(url1)
    clean2 = normalize_url(url2)
    assert clean1 == clean2

    hash1 = sha256_hex(clean1)
    hash2 = sha256_hex(clean2)
    assert len(hash1) == 64
    assert hash1 == hash2

    fp1 = compute_content_fingerprint("Cyclone Alert Issued for Coastal Areas", "thehindu.com")
    fp2 = compute_content_fingerprint("   CYCLONE   ALERT ISSUED   FOR COASTAL AREAS   ", "THEHINDU.COM")
    assert fp1 == fp2
    assert len(fp1) == 64
