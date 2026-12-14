# UI checklist (final polish)

**Seen** = looked at in the Playground's off-screen shots (desktop, not an iPhone). **Built** = compiles
for iOS, not seen working. **Check** = only the iPhone or the live Playground can show it.

| Item | State | Notes |
|---|---|---|
| Video menu: grouped, compact rows | Seen | Video, Playback, Modes, Other |
| Video menu: about 2/3 high, scrolls inside, drag down closes | Check | The off-screen shots can't draw a bottom sheet |
| Voice search (microphone in the search bar) | Built | Apple's recognizer; on the device where iOS can, else Apple's server. Two new permissions. The Playground fakes the words |
| One chip, Home's | Seen | |
| One switch (`AppSwitch`), one search field | Seen | Player's autoplay switch is its own, by design |
| Corner radius, type, dividers, sheets, dialogs | Seen in part | One theme (corners 0.6); buttons stay Material's pills |
| Bottom bar: safe area, rounded, slightly translucent | Seen | Solid with Reduce Transparency |
| Light / dark / follow the system | Seen | |
| Large text | Seen at 160% | Capped at 160%; iOS's accessibility sizes go to 300% |
| Reduce Motion | Built | Opening, page changes, chips. Material sheets and the video sheet still move |
| Reduce Transparency | Built | Bottom bar. No blur anywhere to remove |
| Increase Contrast | Built | Quieter text and hairlines move toward the text colour |
| Speed control | Seen (round 2) | |
| Logo and opening | Seen | As approved |
| Music chip lists songs | Seen with stand-in songs | Real list from YouTube: Check |
| New blur, animation, effects | None added | |

## Not possible to sync from iOS by itself

The app draws with Compose, not UIKit: Apple's materials, sheet physics, SF font and switches do not
follow iOS updates. They are drawn to look like them.
