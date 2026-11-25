"""Times the app's main read queries on a database: python db_bench.py <db> [runs] [-plan]

Use it before and after a query change, on a database from db_fixture.py. Host timings only compare
versions with each other; they are not device timings.
"""
import pathlib, sqlite3, statistics, sys, time
VIEWS = pathlib.Path(__file__).resolve().parents[3] / "data/src/main/sqldelight/tachiyomi/view"
db = sqlite3.connect(sys.argv[1]); runs = int(sys.argv[2]) if len(sys.argv) > 2 else 5
parent = db.execute("select parent_id from animes where parent_id is not null limit 1").fetchone()[0]
Q = {
 "library": "SELECT * FROM libraryView WHERE libraryView.favorite = 1",
 "history": """SELECT id, seenAt FROM historyView WHERE historyView.seenAt > 0 AND maxSeenAtEpisodeId = historyView.episodeId
               AND lower(historyView.title) LIKE ('%' || '' || '%') ORDER BY seenAt DESC""",
 "updates": "SELECT * FROM updatesView WHERE dateUpload > 0 LIMIT 500",
 # The query the app runs, read from its .sq file
 "seasons": (VIEWS / "animeseasonsView.sq").read_text(encoding="utf-8").split("getAnimeSeasonsById:" + chr(10))[1].split(";" + chr(10))[0].replace(":parentId", str(parent)),
}
for name, sql in Q.items():
    times, n = [], 0
    for _ in range(runs):
        t = time.perf_counter(); n = len(db.execute(sql).fetchall()); times.append((time.perf_counter() - t) * 1000)
    print(f"{name:8} rows={n:5} median={statistics.median(times):8.1f} ms  min={min(times):8.1f} ms")
if "-plan" in sys.argv:
    for name, sql in Q.items():
        print("==", name); [print("  ", r[3]) for r in db.execute("EXPLAIN QUERY PLAN " + sql)]
