"""Builds a large synthetic library from a schema snapshot, for measuring queries.

Usage: python db_fixture.py data/src/test/resources/schema/<version>.db <out.db>

2,000 entries (one in ten with three seasons, some merged), 10-80 episodes each, history for about 30% of
episodes, categories and excluded scanlators. Seeded, so every run builds the same data. It runs ANALYZE at
the end; drop sqlite_stat1 to match a device database, which has no statistics.
"""
import random, shutil, sqlite3, sys
random.seed(7)
shutil.copy(sys.argv[1], sys.argv[2])
db = sqlite3.connect(sys.argv[2])
db.execute("PRAGMA foreign_keys=OFF")
cols = {t: [r for r in db.execute(f'PRAGMA table_info("{t}")')] for t in ("animes", "episodes", "history", "animes_categories", "categories", "merged", "excluded_scanlators")}
def row(table, **values):
    r = {}
    for _, name, kind, notnull, default, pk in cols[table]:
        if pk or default is not None: continue
        if notnull: r[name] = 0 if kind.upper().startswith(("INT", "REAL")) else ""
    r.update(values)
    return r
def insert_many(table, rows):
    if not rows: return
    names = sorted({k for r in rows for k in r})
    db.executemany(f'INSERT INTO "{table}" ({",".join(names)}) VALUES ({",".join("?"*len(names))})', [[r.get(n) for n in names] for r in rows])
for c in range(1, 9):
    db.execute("INSERT INTO categories(name, sort, flags) VALUES (?,?,0)", (f"Cat {c}", c))
anime_rows, next_id = [], 1
plain, parents = [], []
for i in range(2000):
    kind = "parent" if i % 10 == 0 else "plain"
    anime_rows.append(row("animes", _id=next_id, source=random.choice([1, 2, 3, 6969 if i % 97 == 0 else 1]), url=f"/a/{i}", title=f"Anime {i}",
        favorite=1 if i % 5 else 0, initialized=1, status=1, fetch_type=0 if kind == "parent" else 1, date_added=i, season_number=-1))
    (parents if kind == "parent" else plain).append(next_id); next_id += 1
for p in parents:
    for s in range(3):
        anime_rows.append(row("animes", _id=next_id, source=1, url=f"/s/{p}/{s}", title=f"Season {s}", favorite=0, initialized=1, status=1, fetch_type=1, parent_id=p, season_number=s+1))
        plain.append(next_id); next_id += 1
insert_many("animes", anime_rows)
ep_rows, ep_id = [], 1
for a in plain:
    for e in range(random.randint(10, 80)):
        ep_rows.append(row("episodes", _id=ep_id, anime_id=a, url=f"/e/{a}/{e}", name=f"E{e}", scanlator=random.choice([None, "A", "B"]),
            seen=int(random.random() < 0.4), bookmark=int(random.random() < 0.05), fillermark=0, episode_number=float(e), source_order=e,
            date_fetch=1700000000000+e, date_upload=1700000000000+e, last_second_seen=random.randint(0, 1400), total_seconds=1440))
        ep_id += 1
insert_many("episodes", ep_rows)
insert_many("history", [row("history", episode_id=r["_id"], last_seen=1700000000000+r["_id"], time_watch=60) for r in ep_rows if random.random() < 0.3])
insert_many("animes_categories", [row("animes_categories", anime_id=a["_id"], category_id=random.randint(1, 8)) for a in anime_rows if a["favorite"]])
insert_many("excluded_scanlators", [row("excluded_scanlators", anime_id=a, scanlator="B") for a in plain[::25]])
merges = [a["_id"] for a in anime_rows if a["source"] == 6969]
insert_many("merged", [row("merged", info_anime=1, get_episode_updates=1, episode_sort_mode=0, episode_priority=0, download_episodes=1, merge_id=m, merge_url="", anime_id=a, anime_url="", anime_source=1) for m in merges for a in random.sample(plain, 3)])
db.commit(); db.execute("ANALYZE"); db.commit()
print({t: db.execute(f'select count(*) from "{t}"').fetchone()[0] for t in ("animes", "episodes", "history", "merged")})
