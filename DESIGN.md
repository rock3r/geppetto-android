# Geppetto's design

Geppetto looks like a small puppet theatre in black and white. The phone holds the strings, and the
Mac hangs from them. This file says which rules make it look that way, so that new screens fit in.

## The idea

- **Strings.** A Mac hangs on two thin lines that come from the top edge. The cards in the Mac list
  hang on them, and so does the Mac on the connecting screen. When a connection is lost, the strings
  are cut and the Mac tilts. Use strings only for Macs, never as decoration. The app icon and the
  notification icon are the one exception: there the pointer hangs on the strings.
- **Spotlight.** Material's "sunny" shape is the light on the stage. It marks the one thing that
  matters on a screen. Use it at most once or twice per screen.
- **The curtain.** While Geppetto connects, the stage covers the screen. When the picture arrives, the
  stage moves up and out, like a curtain. Input to the Mac never waits for this animation.

## Colour

Everything is black, white or a neutral grey. Dynamic colour is off, because a wallpaper tint would
break this. The values are in `ui/theme/Color.kt`; screens use only theme roles.

- **Red is the only colour.** It means trouble or a recording in progress. Never use it for anything
  else, not even for Disconnect.
- **A lit card means "ready".** A saved Mac seen on the network, or over a VPN, gets the
  strongest contrast. The others stay quiet. The card also says "On this network", "Over
  Tailscale" or "Over VPN", with an icon, so the meaning does not depend on colour.
- **Dark mode is pure black.** The light theme is almost white.
- **A session is always dark**, in both themes, so that nothing around the Mac's picture shines.

## Type

| Use | Font |
|---|---|
| Screen titles and names of Macs | Bowlby One |
| Everything else | Figtree |

Both fonts are inside the app (`res/font`), so they work without a network or Google Play services.
Their licences are in the list of open-source licences. Bowlby One is loud: use it for a few words,
never for a sentence.

## Shape and icons

- Cards have 28 dp corners. Rows that belong together form one card with thin gaps.
- Icons are lines on a 24 dp grid, in `ui/stage/StageIcons.kt`. In a session every icon has a name
  under it.
- Each kind of Mac has its own icon: laptop, iMac, Mac mini, Mac Studio and Mac Pro. A Mac that has not
  told its model has the plain screen.
- The app icon is the Mac's pointer on two strings in front of the spotlight. It is one shape, so the
  themed icon is the same drawing. The notification icon is the pointer and strings alone.
- Geppetto Helper shows the same pointer, strings and spotlight. Its light fades towards the edge and
  its strings are thinner, because a Mac shows the icon larger. Its app icon is an Icon Composer file,
  `mac-helper/Resources/AppIcon.icon`, with the spotlight, the strings and the puppet as separate
  layers. Its menu bar icon is `MenuBarIcon.svg`, which macOS tints.

## Layout

- The Mac list is a grid that adds columns when there is room.
- On the connecting screen the words go under the Mac in a tall window, and beside it in a wide one.
- Report a problem has one column, with its buttons at the bottom. From 840 dp wide it has two: the
  buttons stay on the left, and the report's contents open on the right.
- Content stays clear of system bars and camera cutouts. Only strings and the Mac's picture may go
  under them.
- Text must work at twice the normal size. Controls wrap to more rows instead of hiding.
- Touch targets are at least 48 dp.

## Seeing every screen

The debug build has a gallery that shows each screen with example data and needs no Mac:

```bash
adb shell am start -n dev.sebastiano.geppetto.debug/dev.sebastiano.geppetto.app.debug.GalleryActivity --es scene list
```

The scenes are `list`, `empty`, `shared`, `found`, `sign-in`, `edit`, `settings`, `report`, `connecting`,
`ended`, `someone`, `session` and `curtain`.
