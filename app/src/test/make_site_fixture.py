"""Regenerates resources/site_fixture.enc with the website's own encrypt() (cryptid11/timeline).

    python3 make_site_fixture.py ~/testtemp/gmaps
"""
import gzip, json, os, sys

sys.path.insert(0, sys.argv[1])
from build_site import encrypt  # noqa: E402  the exact code that writes the live data.enc

SECRET = "tést+key"
bundle = {"apiKey": "not-a-real-key", "files": {
    "2019/2019_MAY.json": {"timelineObjects": [
        {"placeVisit": {"location": {"latitudeE7": 455000000, "longitudeE7": 91900000, "name": "Named Place",
                                      "address": "Via Roma 1", "placeId": "P1"},
                         "duration": {"startTimestamp": "2019-05-01T08:00:00.123Z", "endTimestamp": "2019-05-01T09:00:00Z"}}},
        {"placeVisit": {"location": {"latitudeE7": 455100000, "longitudeE7": 91800000, "placeId": "P2"},
                         "duration": {"startTimestamp": "2019-05-01T12:00:00+02:00", "endTimestamp": "2019-05-01T13:00:00+02:00"}}},
        {"activitySegment": {"startLocation": {"latitudeE7": 455000000, "longitudeE7": 91900000},
                              "endLocation": {"latitudeE7": 455100000, "longitudeE7": 91800000},
                              "duration": {"startTimestamp": "2019-05-01T09:00:00.123456Z", "endTimestamp": "2019-05-01T09:30:00Z"},
                              "distance": 1500, "activityType": "WALKING",
                              "simplifiedRawPath": {"points": [
                                  {"latE7": 1, "lngE7": 1},
                                  {"latitudeE7": 455000000, "longitudeE7": 91900000, "timestamp": "2019-05-01T09:00:00Z"},
                                  {"latitudeE7": 455050000, "longitudeE7": 91850000, "timestamp": "2019-05-01T09:15:00Z"},
                                  {"latitudeE7": 455100000, "longitudeE7": 91800000, "timestamp": "2019-05-01T09:30:00Z"}]}}},
        {"activitySegment": {"startLocation": {"latitudeE7": 455100000, "longitudeE7": 91800000},
                              "endLocation": {"latitudeE7": 455000000, "longitudeE7": 91900000},
                              "duration": {"startTimestampMs": "1556708400000", "endTimestampMs": "1556710200000"},
                              "activities": [{"activityType": "IN_BUS", "probability": 90}]}},
        {"somethingElse": {}},
    ]},
    "TimelinePlaceCache.json": {
        "P1": {"displayName": "Cache Name Ignored", "formattedAddress": "ignored"},
        "P2": {"displayName": "Cafe Test", "formattedAddress": "1 Test St"},
        "P3": {"isMissing": True},
    },
}}
raw = json.dumps(bundle, separators=(",", ":")).encode()
out = os.path.join(os.path.dirname(os.path.abspath(__file__)), "resources", "site_fixture.enc")
with open(out, "wb") as f:
    f.write(encrypt(gzip.compress(raw), SECRET))
print("wrote", out)
