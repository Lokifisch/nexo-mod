# Replay Buffer

Off by default. Keeps the last 30 seconds of the screen in memory (a frame every 2 ticks, 540p JPEG, 96 MB cap, no sound). The unbound Save Replay key writes `nexo-replays/*.mp4` through ffmpeg. Files are plain and unencrypted by the owner's choice; nothing is uploaded ([[Privacy Principles]]).

`NexoFfmpeg` uses a copy in the shared data folder, then ffmpeg on the PATH, then (only on a save press) a pinned download verified by size and SHA-256. The Linux hash was never re-derived and the download path has never run. Independent of Flashback, whose licence forbids reading or bundling it ([[Third-party and Licences]]). Check: `replay-check` ([[Testing Tools]]).
