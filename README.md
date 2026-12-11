# tv-dom

A small Android TV home screen: seven day calendar, lights, readings, apps and TV inputs.
Data is pushed to it over ADB as base64 JSON. Its only network call toggles a light, using a local
address that Home Assistant supplies at run time (none is stored in this repository).

Derived from ideas and code in [mihirgupta0900/tv-home](https://github.com/mihirgupta0900/tv-home) (MIT).
