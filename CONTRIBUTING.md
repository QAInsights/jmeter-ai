# Contributing

## UI changes
All Swing UI work must follow the **[H3 design language](docs/design/H3.md)**: use `ThemeColors`/`UiTokens` tokens and `gui.ds` components, support Darcula, Light, zoom and Reduce Motion, and complete the UI design gate in the PR template. Include Darcula and Light screenshots.

## Build and test
```
xvfb-run -a mvn -B -ntp test
```
