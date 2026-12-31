# PicoChat

Copyright (C) 2026 Sano Bld

PicoChat is free software: you can redistribute it and/or modify it under the
terms of the GNU General Public License, version 3, as published by the Free
Software Foundation. It is distributed WITHOUT ANY WARRANTY; see the `LICENSE`
file for the full text.

## Licensing history

Versions released before the switch to GPL-3.0 were published under the MIT
License. Copies of those versions remain under the MIT License; all later
versions are under GPL-3.0.

## Third-party work

### Code and design (GPL-3.0)

- [LastStats](https://github.com/SanoBld/LastStats) — Copyright (C) 2026 Sano Bld, GPL-3.0.
  The theme, the shared components, the navigation, the animations, the appearance settings, the desktop
  window frame and part of the translations are copied from it.
- [Metrolist](https://github.com/MetrolistGroup/Metrolist) — Copyright (C) 2026 Metrolist Project, GPL-3.0.
  Through LastStats: the bubble selection menu (`M3PopupMenu`, from `ExpressiveSelectionMenu`), the extra colour
  styles (Dynamic, Expressive, Rainbow, Fruit salad, Content, Grey), the page transitions, the filters
  (`M3FilterGroup`, from `PeriodButtons`) and the settings home (grouped sections) are adapted from it.
- [Tomato](https://github.com/nsh07/tomato) — Copyright (C) 2026 Nishant Mishra, GPL-3.0.
  Through LastStats: the floating tab bar, the segmented settings rows and the expressive title font settings follow it.

Those parts keep their original copyright notices in addition to the one above.

### Logos

- [Lobe Icons](https://github.com/lobehub/lobe-icons) 1.107.0, MIT License, Copyright (c) 2023 LobeHub: the logos of the
  AIs, their makers and services, GitHub and Bing.
- [Simple Icons](https://github.com/simple-icons/simple-icons) 16.41.0, CC0 1.0: DuckDuckGo and Mojeek.

The source files and the few changes made to them are in `tools/brand-logos/`. All names and logos are trademarks of
their owners. They only show which AI or service is meant: PicoChat is not affiliated with or endorsed by them.

### Libraries

Kotlin, Compose Multiplatform, Material Icons, androidx.graphics shapes, kotlinx (coroutines, serialization,
datetime), Ktor, OkHttp, Okio, Coil, AndroidX, JNA, PDFBox, cryptography-kotlin and sherpa-onnx are under the Apache License 2.0.
llama.cpp, MaterialKolor and FileKit are under the MIT License.

### Voice models, downloaded by the person

[Supertonic 3](https://huggingface.co/Supertone/supertonic-3) by Supertone, under the OpenRAIL-M License (its use
restrictions apply to what is said with it). NVIDIA Canary 180M flash, under CC BY 4.0.

### Fonts

Google Sans Flex, Inter, Roboto, Roboto Slab, Open Sans, Space Grotesk, Space Mono, Dancing Script, Mynerve,
Single Day, Spirax and Betania Patmos GDL are under the SIL Open Font License 1.1 (Roboto also under Apache-2.0).
The Nothing fonts (Ndot 55, Ndot 57, NType 82) are © Nothing Technology Ltd.; they come from LastStats as they
were shipped there.

The full list, with links, is in the app under Settings, About.
