import html
import re
from typing import Optional

TAG_RE = re.compile(r"<[^>]+>")
WHITESPACE_RE = re.compile(r"\s+")
PUNCT_SPACING_RE = re.compile(r"\s+([.,;:!?])")


def sanitize_text(raw_text: Optional[str], max_length: int = 1000) -> Optional[str]:
    """
    Strips HTML tags, decodes HTML entities, normalizes whitespace and punctuation, and truncates
    to max_length to strictly avoid storing full copyrighted article bodies.
    """
    if not raw_text or not isinstance(raw_text, str):
        return None

    # Strip HTML tags
    no_html = TAG_RE.sub(" ", raw_text)
    # Decode entities like &amp;, &quot;, &#39;
    unescaped = html.unescape(no_html)
    # Normalize excessive spaces and linebreaks
    clean = WHITESPACE_RE.sub(" ", unescaped).strip()
    # Normalize punctuation spacing (e.g. "word ." -> "word.")
    clean = PUNCT_SPACING_RE.sub(r"\1", clean)

    if not clean:
        return None

    if len(clean) > max_length:
        clean = clean[: max_length - 3].rstrip() + "..."

    return clean


def truncate_excerpt(text: Optional[str], max_length: int = 1000) -> Optional[str]:
    """Truncates excerpt to max_length without violating article bounds."""
    return sanitize_text(text, max_length=max_length)
