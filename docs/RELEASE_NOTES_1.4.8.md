### Fix
- **The TV interface did not start in 1.4.6 and 1.4.7** (no sign-in screen, no menus): the new start timeline was placed before the interface object existed, which stopped the whole script at load. It now comes after it; everything else from 1.4.6 and 1.4.7 is unchanged.

> Signed with the project's release key when the repository has one, otherwise with a temporary key: if Android refuses to install it over an older build, uninstall that one first (you will sign in again).
