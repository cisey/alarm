"""Offline, exact SQLite migration SQL and resource regressions (not Android runtime)."""
import re
import sqlite3
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(__file__).resolve().parents[1]
source = root / "app/src/main/java/com/cisey/alarm"
res = root / "app/src/main/res"
# V1 schema is unchanged from asama-4/61b798b AlarmDatabaseHelper.kt.
historical_table = """CREATE TABLE alarms (
    _id INTEGER PRIMARY KEY AUTOINCREMENT, hour INTEGER NOT NULL,
    minute INTEGER NOT NULL, days_mask INTEGER NOT NULL DEFAULT 0,
    enabled INTEGER NOT NULL DEFAULT 1, label TEXT NOT NULL DEFAULT '',
    ringtone_uri TEXT, vibrate INTEGER NOT NULL DEFAULT 1,
    gentle_wake INTEGER NOT NULL DEFAULT 1, snooze_minutes INTEGER NOT NULL DEFAULT 10,
    next_trigger_utc INTEGER NOT NULL DEFAULT 0, snooze_until_utc INTEGER NOT NULL DEFAULT 0
)"""
helper = (source / "AlarmDatabaseHelper.kt").read_text(encoding="utf-8")
names = dict(re.findall(r'const val (COL_\w+|TABLE_ALARMS) = "([^"]+)"', helper))
def expand(sql):
    return re.sub(r'\$(COL_\w+|TABLE_ALARMS)', lambda m: names[m.group(1)], sql)
fresh_sql = expand(re.search(r'"""\s*(CREATE TABLE .*?)\s*"""', helper, re.S).group(1))
migration_sql = [expand(q) for q in re.findall(r'db.execSQL\("(ALTER TABLE .*?)"\)', helper)]
assert len(migration_sql) == 2
with sqlite3.connect(":memory:") as old, sqlite3.connect(":memory:") as fresh:
    old.execute(historical_table)
    old.execute("INSERT INTO alarms (hour, minute, label, snooze_until_utc) VALUES (7, 30, 'test', 1234)")
    before = old.execute("SELECT * FROM alarms").fetchone()
    for sql in migration_sql:
        old.execute(sql)
    assert old.execute("SELECT * FROM alarms").fetchone() == before + (0, -1)
    fresh.execute(fresh_sql)
    assert old.execute("PRAGMA table_info(alarms)").fetchall() == fresh.execute("PRAGMA table_info(alarms)").fetchall()
print("Migration SQL: V1 row preserved; V2 schema identical")

a = "{http://schemas.android.com/apk/res/android}"
manifest = ET.parse(root / "app/src/main/AndroidManifest.xml")
permissions = {x.get(a + "name") for x in manifest.findall("uses-permission")}
assert len(permissions) == 8 and "android.permission.INTERNET" not in permissions
layout = ET.parse(res / "layout/activity_alarm_edit.xml").getroot()
rows = [[v for v in x if (v.get(a+"id") or "").startswith("@+id/day")] for x in layout.iter()]
rows = [r for r in rows if r]
assert [len(r) for r in rows] == [4, 3]
assert all(c.get(a+"minHeight") == "48dp" for r in rows for c in r)
assert (320-40-3*4)/4 >= 48  # compact 320dp, not a physical measurement
alert = ET.parse(res / "layout/activity_alarm_alert.xml").getroot()
assert alert.tag == "ScrollView"
assert {x.get(a+"id") for x in alert.iter() if x.get(a+"id")} >= {"@+id/snoozeButton", "@+id/dismissButton"}
system = (source / "AlarmSystem.kt").read_text(encoding="utf-8")
assert '"missed-alarm-${alarm.id}"' in system and "and 0x3FF" not in system
print("Source permission, compact day targets, alert controls and full missed notification tags: OK")
