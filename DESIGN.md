# Pinyin Keys — Design System (`DESIGN.md`)

Calm, human-crafted design tokens and UX rules for the Pinyin Keys Android IME and companion Settings app. Designed for everyday daily-driver typing on both narrow foldable cover screens and wide inner screens.

---

## 1. Visual Direction
- **Tone:** Quiet, utilitarian, tactile—modeled after native system keyboards and calm consumer apps.
- **Restraint:** One signature brand accent (**Blue**) reserved strictly for active states and primary CTAs. Never flood screens with saturated backgrounds, gradients, or decorative badges.
- **Parity:** Light and Dark modes are designed intentionally with layered neutrals (never raw inversions), meeting WCAG AA contrast (`>= 4.5:1` body text, `>= 3:1` controls).

---

## 2. Color System (Semantic Tokens)

| Token | Light | Dark | Usage |
| :--- | :--- | :--- | :--- |
| `canvas` | `#F6F7F9` | `#0D0F14` | App screen background |
| `surface` | `#FFFFFF` | `#161920` | Grouped settings cards, sentence cards, inputs |
| `elevated` | `#EEF1F6` | `#20242E` | Subtle controls, secondary pills, active chips |
| `textPrimary` | `#111318` | `#F2F4F8` | Titles, key labels, primary row labels, hanzi |
| `textSecondary` | `#5F6672` | `#9AA2B1` | Row summaries, metadata, hints, chevrons |
| `hairline` | `#E3E6EC` | `#262B36` | `0.5dp–1dp` inset dividers and card strokes |
| `accent` | `#2F6BFF` | `#7FA6FF` | Primary CTAs (`Save`, `Insert`), active mode/radio/switch |
| `onAccent` | `#FFFFFF` | `#0B1426` | Foreground on accent (`>= 4.5:1` contrast) |
| `danger` | `#D92D20` | `#F97066` | Destructive actions and inline error banners |
| `success` | `#12B76A` | `#32D583` | Verified checkmarks and completed practice/guided items |

Keyboard themes (`THEMES` in `KeyboardUi.kt`) keep user-selectable matte palettes (`System`, `Dark`, `Light`, `Black`, `Green Shadow`, `Midnight`, `Sakura`), with `onAccentColor()` automatically picking dark or white foreground text for WCAG AA contrast on every theme. **`Green Shadow`** uses a low-saturation matte dark forest palette (`#151B17` canvas, `#1B231E` toolbar, `#303E35` keys, `#222C26` function keys, `#45574B` pressed, `#EDF2EE` labels, `#86A891` muted sage accent). Each theme also derives `hairline`, `keyRim`, `keyLip` (subtle `1dp` bottom bevel), `card`, and `accentMuted` tokens for tactile keycap depth and flat card separation.

---

## 3. Spacing Scale (Strict 4dp Grid)

All margins, paddings, and gaps use the `4dp` grid:
- **`4dp`** — tight icon-to-label gap, chip vertical padding
- **`8dp`** — control gaps, key gaps, compact card spacing
- **`12dp`** — card internal padding, list item spacing
- **`16dp`** — screen horizontal padding, section card padding
- **`20dp` / `24dp`** — vertical section separation
- **`32dp`** — major section breaks / bottom scroll clearance

---

## 4. Typography & Hierarchy

System sans-serif + native CJK fallback (`Roboto` / `Noto Sans CJK`):
1. **Page Title:** `24sp` SemiBold (tight line height, calm header)
2. **Section Label:** `12sp` SemiBold uppercase-friendly / muted `textSecondary` above grouped cards
3. **Body / Row Label:** `16sp` Medium/Regular (`1.45` line height)
4. **Secondary / Summary:** `13sp–14sp` Regular `textSecondary`
5. **Hanzi & Pinyin Display:** `24sp` Hanzi (`textPrimary`), `15sp` Medium Pinyin (tone-colored or `accent`)

---

## 5. Surfaces, Radii & Elevation
- **Keys & small buttons:** `8dp` radius
- **Cards & text inputs:** `12dp` radius with `0.5dp–1dp` `hairline` border (flat, zero heavy drop shadows)
- **Banners & setup cards:** `16dp` radius
- **Pills & circular icon buttons:** `999dp` (full pill)
- **Inset dividers:** `0.5dp` `hairline` inset `16dp` from left edge inside grouped cards

---

## 6. Layout, Ergonomics & Anti-Clutter Rules
- **Responsive container:** Settings & Saved screens cap content width at `600dp` (centered) for foldable inner screens and tablets, with `safeDrawingPadding()` and `enableEdgeToEdge()`.
- **Header budget:** Max 3 interactive controls per header; use native `ArrowBack` (`48x48dp`) on pushed screens.
- **Touch targets:** Minimum `44–48dp` for interactive settings rows, header buttons, and primary CTAs; full-row clickable list items with subtle `ChevronRight` affordance.
- **Top ribbon & Tools drawer:** Every ribbon state (`Toolbar`, `SuggestionBar`, `CandidateBar`, `PasteBar`, `CorrectionBar`, panel headers) shares a fixed `48dp` height framed by `0.5dp` top and bottom hairlines (zero layout shift). The idle ribbon stays calm and frameless: a left `GridView` Tools toggle opens a clean 2-row labeled Tools drawer (`Mode`, `Tone`, `Explain`, `Clipboard`, `Text edit`, `One-handed`, `Undo`, `Settings`), a single contextual primary pill (`Translate`, `Insert`, `Practice`, or `Hint`) anchors the left-center, and only high-frequency frameless utility icons (`Undo` when available, `Emoji`, `Clipboard`) sit on the right.
- **Sculpted keys & vector iconography:** All function keys (`Shift`, `Caps Lock`, `Backspace`, `Enter/Send/Search/Done`) and `EditPanel` arrows use crisp Material outlined vector icons (never raw Unicode symbols). Keycaps pair a subtle `0.5dp` rim and `1dp` bottom shadow lip (`depresses 1dp` on press); the Enter/Action key uses the theme's signature accent color as the keyboard's single primary CTA.
- **Consistent loading skeleton:** `AssistState.Loading` renders a fixed-geometry `SentenceCard` skeleton matching the loaded card height to eliminate layout jump (CLS).
- **Consistent iconography:** Material outlined vector icons throughout UI chrome (no raw emoji glyphs for pins, close buttons, or image placeholders).
- **Plain, literal copy:** Short, direct labels with no filler paragraphs, no colored left borders, and badges reserved for exceptions (missing key, errors).

---

## 7. Motion & Haptics
- **Transitions:** Fast `160–200ms` fade/slide transitions between Settings pages and suggestion changes.
- **Key press feel:** Immediate touch-down commit with subtle `0.92f` spring scale.
- **Haptics:** Centralized `Haptics` helper (`CLOCK_TICK`, `KEYBOARD_TAP`, `CONFIRM`, `REJECT`) using zero-permission `View.performHapticFeedback`.
