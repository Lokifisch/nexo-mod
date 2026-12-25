# LAN Tunnel

Share a single-player world over the internet (`lantunnel/`, QUIC via QUIClime, adapted from the MIT e4mc project, see [[Third-party and Licences]]). Defaults to Nexo's own relay `relay.nexomc.dev:25570`. Friends join `<three-words>.relay.nexomc.dev` on TCP 25565, not through SRV, because the client would then lose the tunnel's name in the handshake.

The tunnel verifies the relay certificate is for the relay's name. An old e4mc-style config is migrated once; a user-set relay is kept.

The launcher uses the same relay for hosted servers: [[Relay Tunnel]], [[Server Hosting]]. See also [[Paper Server Hosting]], [[Privacy Principles]].
