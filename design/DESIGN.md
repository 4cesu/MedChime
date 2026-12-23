# MedChime design

Approved 2026-12-24. Style B, "Now line". Reference: `mockups/app-screens.html`.
The real screens are built in Jetpack Compose from these rules. The HTML is a drawing, not app code.

**The idea:** the screen is split like a capsule. Sky above the seam is done, navy below is still to come,
and what is due now sits on the seam.

## Colours

| Role | Light | Dark |
|---|---|---|
| Sky (background) | `#D5E8FB` | `#2B3768` |
| Navy (lower half, menu) | `#1D2550` | `#0D1230` |
| Ink | `#1D2550` | `#F1F5FF` |
| Soft ink | `#465080` | `#C3CDF0` |
| Card | `#FFFFFF` | `#46548F` |
| Line | `#B3CBE4` | `#5B69A5` |
| Danger text | `#B01E3D` | `#FFC2CB` |
| Red, main button, text white | `#D42C4E` | `#D42C4E` |
| Warning, text `#3D2C00` | `#FFE08A` | `#FFE08A` |

On navy: white, second text `#C3CDF0`, buttons `#36407A`. App icon background `#E23A57`.
Status is always written in words too, never shown by colour alone.

## Type

Figtree, bundled so it works offline (`Figtree-OFL.txt`).
Alarm time 66 sp 800, screen title 26 sp 700, main button 20 sp 700, names 18 to 21 sp 700, body 17 sp, small 15 sp.

## Shape

Lower half and menu 46 dp corners, seam card 60 dp, groups 28 dp, fields 18 dp, buttons fully round.
Tap targets at least 48 dp. No shadows. One red button per screen.

## Screen sizes

Decided by window width, so split screen and foldables work too.

| Width | Layout |
|---|---|
| Under 600 dp | Bottom menu, one column |
| 600 dp and up | Side menu. Forms and lists keep a readable width |
| 720 dp and up beside the menu | Two panes: Today (now and earlier / later), History (calendar / day), Medicines in two columns |

The alarm puts time and buttons side by side when the window is wider than tall.

## Motion

Only in answer to a tap. Nothing loops.
