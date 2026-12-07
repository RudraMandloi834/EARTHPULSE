import re
from datetime import datetime, timezone
from typing import Any, Optional
from dateutil import parser as dateutil_parser


def parse_publication_date(date_val: Optional[Any]) -> Optional[datetime]:
    """
    Deterministically parses an article publication date string or epoch into a UTC datetime.
    Handles ISO-8601, RFC 2822/1123, epoch timestamps, and standard publisher date strings.
    Never invents or fabricates dates: returns None if input is empty, invalid, or unparseable.
    """
    if date_val is None:
        return None

    # Handle numeric UNIX epoch directly
    if isinstance(date_val, (int, float)):
        val = float(date_val)
        if val > 1_000_000_000_000:  # milliseconds
            return datetime.fromtimestamp(val / 1000.0, tz=timezone.utc)
        elif val > 1_000_000:  # seconds
            return datetime.fromtimestamp(val, tz=timezone.utc)
        return None

    if not isinstance(date_val, str):
        return None

    raw = date_val.strip()
    if not raw:
        return None

    # Handle numeric UNIX epoch represented as string
    if raw.isdigit():
        try:
            val = int(raw)
            if val > 1_000_000_000_000:  # milliseconds
                return datetime.fromtimestamp(val / 1000.0, tz=timezone.utc)
            elif val > 1_000_000:  # seconds
                return datetime.fromtimestamp(val, tz=timezone.utc)
        except Exception:
            pass

    # Clean standard trailing timezone abbreviations if needed or parse with dateutil
    try:
        dt = dateutil_parser.parse(raw)
        if dt.tzinfo is None:
            # If no timezone specified, treat as UTC
            dt = dt.replace(tzinfo=timezone.utc)
        else:
            # Convert to UTC
            dt = dt.astimezone(timezone.utc)

        # Sanity check: publication date cannot be far in future (e.g. > 1 day ahead)
        now = datetime.now(timezone.utc)
        if (dt - now).total_seconds() > 86400:
            return None

        # Sanity check: publication date cannot be prior to year 1990 for web news
        if dt.year < 1990:
            return None

        return dt
    except Exception:
        return None
