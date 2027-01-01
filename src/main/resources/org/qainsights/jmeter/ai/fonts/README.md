# Bundled fonts

All fonts here are licensed under the SIL Open Font License 1.1. Each family's license file sits
next to it and ships in the jar.

The interface fonts are renamed inside the font files so that a copy of the same family installed
on the user's machine cannot replace them. The public names stay in settings and the font picker;
`Appearance.bundledFamily` maps one to the other.

| File | Family name in the file | Source |
| --- | --- | --- |
| `Inter.ttf` | FeatherWand Inter | Inter 4.001 variable font, renamed |
| `Inter-Bold.ttf` | FeatherWand Inter | Static wght 700, opsz 14 instance of `Inter.ttf` (fontTools), renamed |
| `Geist.ttf` | FeatherWand Geist | Geist 1.800 variable font, renamed |
| `Geist-Bold.ttf` | FeatherWand Geist | Static wght 700 instance of `Geist.ttf` (fontTools), renamed |
| `GoogleSans.ttf` | FeatherWand Google Sans | Google Sans 14.000 Regular, renamed |
| `GoogleSans-Bold.ttf` | FeatherWand Google Sans | Google Sans 14.000 Bold from Google Fonts, renamed |
| `SourceSans3.ttf` | FeatherWand Sans | Source Sans 3 3.052 Regular, renamed |
| `SourceSans3-Bold.ttf` | FeatherWand Sans | Source Sans 3 3.052 Bold from Google Fonts, renamed |
| `GeistMono.ttf`, `IBMPlexMono.ttf`, `JetBrainsMono.ttf` | unchanged | Editor fonts, not modified |

Source Sans 3 is renamed to FeatherWand Sans because Adobe reserves the font name "Source" for
its own versions, and the OFL does not allow a modified copy to use a Reserved Font Name. IBM
Plex Mono ("Plex" is reserved) is left unmodified. Copyright and trademark notices inside the
files are unchanged.
