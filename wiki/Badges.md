# Badges

Cross-player badges show which other players run Nexo. A vanilla server discards unknown custom payloads, so it has to happen out of band through the [[Badge Service]].

Direction matters: the client **downloads the whole roster** (8 bytes per member, ETag cached) and matches locally; it never uploads the tab list. This keeps the project from logging who plays with whom ([[Privacy Principles]]).

Registration is proven with Mojang's join/hasJoined ([[Mojang Server Id Shape]]) and renewed daily. The wire format exists in Java and Python; `badge-format-check` guards it ([[Testing Tools]]). The same roster hash keys the public worn-capes list ([[Capes]]).
