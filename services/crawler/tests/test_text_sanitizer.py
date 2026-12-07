from crawler.extractors.text_sanitizer import sanitize_text, truncate_excerpt


def test_sanitize_html_entities_and_whitespace():
    raw = "   Breaking: &quot;Major Storm&quot; strikes coast &amp; causes power outage! \n\n\t "
    clean = sanitize_text(raw)
    assert clean == 'Breaking: "Major Storm" strikes coast & causes power outage!'


def test_strip_html_tags():
    raw_html = "<p>Scientists discover <strong>new species</strong> in <a href='http://bad.com'>deep ocean</a>.</p>"
    clean = sanitize_text(raw_html)
    assert clean == "Scientists discover new species in deep ocean."


def test_truncate_excerpt_limit():
    long_text = "Word " * 300  # 1500 chars
    truncated = truncate_excerpt(long_text, max_length=500)
    assert len(truncated) <= 500
    assert truncated.endswith("...")


def test_empty_and_none_text():
    assert sanitize_text(None) is None
    assert sanitize_text("") is None
    assert sanitize_text("   ") is None
