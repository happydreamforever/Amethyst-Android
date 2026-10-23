# NEB source provenance

Source: https://github.com/Conflux-Union/NotEnoughBandwidth
Branch: 1.21.11
Commit: 92edd82f24ec96ca1378c980538b8f6a94f820e3
License: GPL-3.0; original LICENSE and source attribution are retained.

This is the Amethyst/Paper integration fork. Changes add a version-gated Paper
handshake, Android native packaging, bounded queues and manifests, complete-snapshot
cache hashes (including lighting), and cache-writer session isolation. Defaults keep
light stripping off. Paper uses its own NEB transport adapter rather than Fabric
server mixins; delayed chunk unloading is not enabled on Paper's Moonrise loader.
