# Minecraft In-Game Screen Mod Customization

> **This document has been superseded by [`docs/screens-mod-customization.md`](screens-mod-customization.md).**
>
> The mod's scope grew beyond the title screen — it now covers every Mojang `Screen`
> subclass (and modded ones) via a generic dispatch, with a single JSON config
> (`amethyst-screens.json`) and an SPI for third-party action handlers.
>
> Everything that used to live here is in the new guide:
>
> - Vanilla vs Fabric distinction
> - Per-button hide / replace / add / overlap recipes
> - Title-screen logo replacement
> - Mojang loading-splash override
> - **(new)** Global defaults (`buttonScale`, `fontScale`, `textPrefix/Suffix`, `uppercase`)
> - **(new)** Generic any-screen support without writing Java (`classMap` + auto-derived ids)
> - **(new)** `ActionHandler` SPI for third-party action types
> - **(new)** Diagnostic-sweep recipe
>
> Open [`screens-mod-customization.md`](screens-mod-customization.md) — that's the
> only doc you need to read.
