from datetime import datetime, timezone
import pytest
from crawler.extractors.date_parser import parse_publication_date


def test_parse_iso8601_dates():
    # Standard ISO-8601 with Z
    dt = parse_publication_date("2026-11-10T14:30:00Z")
    assert dt == datetime(2026, 11, 10, 14, 30, 0, tzinfo=timezone.utc)

    # ISO with positive offset (+05:30 IST)
    dt2 = parse_publication_date("2026-11-10T20:00:00+05:30")
    assert dt2 == datetime(2026, 11, 10, 14, 30, 0, tzinfo=timezone.utc)

    # Milliseconds
    dt3 = parse_publication_date("2026-11-10T14:30:00.123Z")
    assert dt3.year == 2026 and dt3.minute == 30


def test_parse_rfc1123_dates():
    dt = parse_publication_date("Tue, 10 Nov 2026 14:30:00 GMT")
    assert dt == datetime(2026, 11, 10, 14, 30, 0, tzinfo=timezone.utc)


def test_parse_unix_timestamp():
    # Seconds
    dt = parse_publication_date(1794321000)
    assert dt is not None
    assert dt.tzinfo == timezone.utc

    # Milliseconds
    dt_ms = parse_publication_date(1794321000000)
    assert dt_ms is not None


def test_reject_future_and_ancient_dates():
    # Year 2099 should be rejected (never invent future dates)
    future = parse_publication_date("2099-01-01T00:00:00Z")
    assert future is None

    # Year 1980 should be rejected
    ancient = parse_publication_date("1980-01-01T00:00:00Z")
    assert ancient is None


def test_invalid_strings():
    assert parse_publication_date("") is None
    assert parse_publication_date(None) is None
    assert parse_publication_date("not-a-date") is None
    assert parse_publication_date("   ") is None
