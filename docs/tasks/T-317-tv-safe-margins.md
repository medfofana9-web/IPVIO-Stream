# T-317 – TV-safe margins

- **Goal:** nothing is cut off on TVs that crop the picture's edges (Med's Samsung TV, photo of 26 Dec 2026).
- **Cause:** `RowPadX` was 24 and the top bar's margin 36 of 1658 design px (1.4 % / 2.2 %). "Adjust screen" was only on the
  Design page, which has no menu entry.
- **Affected files:** `Sidebar.kt` (`TvSafeX`, `TopBarInset`, `TopBarH`), `HomeParts.kt` (`RowPadX`, `RowTitle`), `HomeScreen.kt`
  (`ResumeRow`, big picture height, genre tabs), `Header.kt`, `LiveTab.kt` (category column), `SettingsHub.kt` (`ScreenEdgeSection`).
- **Acceptance:** with the menu at the top, text, buttons and first cards start 5 % from the edge; pictures stay full-bleed;
  Settings > Customize home > Adjust screen opens the calibration.
- **Other apps:** website, Mac and iPhone unchanged on purpose: they are not shown on screens that crop the edges.
- **Risks:** cards are about 7 % narrower; TVs with an existing "Adjust screen" margin now have both margins.
- **Test results:** see WORK_STATE.md.
- **Status:** built on branch `claude/tv-safe-margins`, waiting for Med's approval of the preview. Not released.
