# Images

Screenshots referenced from the top-level `README.md`. Keep them `.webp` (small, lossless
enough for terminal/GUI captures) and commit them — they are part of the documentation.

| File | What it shows | How to reproduce |
|------|---------------|------------------|
| `ownership-failover-rtiddsspy.webp` | `rtiddsspy` watching a track's ownership hand over from the SDPS (CAT062, strength 40) to the primary radar (CAT048, 30) to the backup (20) as each publisher is killed | `scripts/run-native.sh`, then the `kill` commands in the README's "Ownership failover, live over DDS" section |
