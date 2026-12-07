## Summary

## Verification

## UI design gate

If this PR changes the UI, verify each item before merge. Otherwise, mark this section not applicable.

- [ ] Every border, badge, color accent, and animation shows a state or guides the next action.
- [ ] Headings use normal title or sentence case; there are no decorative uppercase section tags.
- [ ] Status badges appear only for non-default or changing states.
- [ ] Copy uses performance engineering language and keeps implementation details in setup or help.
- [ ] UI controls use plain text or consistent vector icons (`ActionIcons` / `BrandLogo`), not emoji.
- [ ] Labels and help use short, direct nouns and verbs without marketing copy or repeated instructions.
- [ ] The UI fits JMeter in both Darcula and Light using `ThemeColors` and `UiTokens`.
- [ ] Any motion is a 120–160 ms state transition, never shimmer or parallax, and can be skipped with Reduce Motion.
