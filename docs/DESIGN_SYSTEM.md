# Design System & UI/UX Specification — Recall

> **Parent Spec:** [RECALL_MASTER_SPECIFICATION.md](RECALL_MASTER_SPECIFICATION.md)  
> **Requirements:** [PRD.md](PRD.md)

---

## 1. Visual Identity & Theme Tokens

- **Aesthetic:** Minimalist, calm, high-precision consumer productivity tool. Zero decorative bloat, zero heavy glassmorphism, zero distracting gradients.
- **Modes:** First-class **Dark Theme (default)** and equally polished **Light Theme**, plus optional Dynamic Color toggle (disabled by default to preserve Recall's signature Charcoal + Indigo/Violet identity).

### Color Palette
| Token | Dark Theme | Light Theme | Usage |
| :--- | :--- | :--- | :--- |
| `background` | `#0E1015` (Deep Charcoal) | `#F8F9FC` (Crisp Off-White) | App canvas |
| `surface` | `#161922` | `#FFFFFF` | Cards, sheets |
| `surfaceVariant` | `#1F2430` | `#EEF1F7` | Chips, search bar, subtle containers |
| `primary` | `#7C6CF6` (Refined Indigo-Violet) | `#5B4CE2` | Primary CTAs, active nav, Recall Lens focus |
| `secondary` | `#9E95F9` | `#7266E8` | Secondary highlights, entity chips |
| `tertiary` | `#38BDF8` (Cool Cyan) | `#0284C7` | Connected Memories & temporal indicators |
| `error` | `#F87171` | `#DC2626` | Errors, destructive confirmations |
| `warning` | `#FBBF24` | `#D97706` | Low-confidence badges, missing media |
| `success` | `#34D399` | `#059669` | Verified extraction, indexed complete |
| `onBackground` | `#F1F3F9` | `#111827` | Primary text |
| `onSurfaceVariant` | `#9CA3AF` | `#4B5563` | Captions, metadata, timestamps |

### Typography & Geometry
- **Font Family:** System `Roboto` / `Inter`-compatible sans-serif for body & UI; `JetBrains Mono` / `FontFamily.Monospace` for extracted PNR codes, UPI IDs, amounts, transaction IDs, and code snippets.
- **Scale:** Material 3 type scale (`displaySmall`, `headlineMedium`, `titleMedium`, `bodyLarge`, `bodyMedium`, `labelMedium`) supporting full Android dynamic font scaling (`sp`).
- **Shapes:** Restrained rounded corners (`8.dp` chips, `12.dp` cards, `16.dp` sheets, `24.dp` search pill); `1.dp` hairline borders (`outlineVariant`) instead of heavy shadows.
- **Edge-to-Edge:** `enableEdgeToEdge()` in `MainActivity`; strict `WindowInsets` (`statusBars`, `navigationBars`, `ime`) handling on every screen.

---

## 2. Navigation Architecture & Responsive Layouts

- **Compact (<600 dp):** Bottom `NavigationBar` with 4 top-level tabs: **Home**, **Search**, **Collections**, **Ask Recall** (hidden on modal/detail flows).
- **Medium / Expanded (>=600 dp foldables & tablets):** `NavigationRail` + two-pane master-detail for Search Results + Lens Detail, and Collections + Collection Detail.

```text
SplashScreen
 ├── (first run) ──► OnboardingPager ──► PermissionPrivacyScreen ──► HomeScreen
 └── (returning / locked) ──► BiometricLockOverlay ──► HomeScreen

Top-Level Tabs:
 ├── HomeScreen ──► IndexingQueueScreen | RemindersScreen | ConnectedMemoriesScreen | RecallCleanScreen | SettingsScreen
 ├── SearchScreen ──► SearchResultsScreen ──► ScreenshotDetailLensScreen
 ├── CollectionsScreen ──► CollectionDetailScreen ──► ScreenshotDetailLensScreen
 └── AskRecallScreen ──► ScreenshotDetailLensScreen (with highlighted evidence)

SettingsScreen ──► PrivacySecurityScreen | HelpAboutLicensesScreen
```

---

## 3. Specification of All 17 Primary Screens

1. **Splash Screen:** System Android 12+ `SplashScreen` API (`installSplashScreen()`); dark charcoal background, Recall monogram; routes immediately (<400 ms) to Biometric Gate, Onboarding, or Home without artificial delays.
2. **First-Time Onboarding:** 3 concise slides (*Capture anything privately*, *Find by meaning or exact ID*, *Act with Recall Lens & Reminders*) + "Try Demo Dataset" or "Get Started" CTA + Skip.
3. **Permission & Privacy Explanation:** Explains Recall's **zero-network offline architecture**, why **Photo Picker** requires no broad gallery permissions, and optional **Notification** permission (deferred until user sets a reminder). No manipulative dark patterns.
4. **Home Dashboard:**
   - Top bar: Recall wordmark, Indexing status pill (if active), Settings icon.
   - Quick Search bar (tapping opens SearchScreen focused with IME).
   - Actionable cards: Pending Reminder Suggestions count, Connected Memory Suggestions count, Recall Clean savings card.
   - Recent Screenshots horizontal/grid rail + Quick FAB (`Import via Photo Picker`).
   - Empty state: "Your visual memory is empty" with **Import Screenshots** and **Load 8 Demo Screenshots** buttons.
5. **Screenshot Indexing Screen:** Live progress bar (`X / Y processed`), current step (`OCR`, `Embedding`, `Entities`), per-item failure list with error reason (e.g., Corrupt file), **Cancel**, **Retry Failed**, and **Pause/Resume** controls.
6. **Natural Language Search:** Auto-focused search input, recent local search history (clearable, excluded if sensitive mode), quick query suggestion chips (`"UPI payment"`, `"train ticket"`, `"internship deadline"`), inline filter bar (Category, Date Range, Content Date vs Capture Date, Include Sensitive toggle if unlocked).
7. **Search Results:** Ranked list/grid toggle; each card displays thumbnail (blurred if sensitive), capture/content date, category pill, and **Explainability Match Chips** (`Exact PNR`, `₹1,485`, `Semantic`, `OCR Snippet`) with highlighted matching snippet. Thresholded empty state explains *why* nothing matched and clarifies OCR-only boundary for purely visual queries.
8. **Screenshot Details & Recall Lens:**
   - Zoomable/pannable high-res viewer with toggleable **Recall Lens Bounding-Box Overlay**.
   - Tapping a box selects text or triggers entity card; long-press copies text.
   - Bottom sheet: **Extracted Entities** grouped by type with provenance & confidence badge (`Verified pattern` vs `Suggested — check value`), one-tap Copy, Open URL, Dial, Share, and **Set Reminder** (if deadline/date found), plus Category chips, Favorite toggle, Sensitive toggle, and Delete.
9. **Smart Collections:** 2-column (3-column on tablet) grid of the 12 built-in smart categories + user-created custom collections + Favorites. Sensitive collection shows lock/mask indicator and hides thumbnail previews until authenticated.
10. **Collection Details:** Filterable grid of screenshots in the collection; multi-select mode for bulk move/re-categorize, add to custom collection, or send to Recall Clean; empty state with CTA to import.
11. **Reminders:** Two sections: **Suggested Deadlines** (Confirm / Edit / Dismiss) and **Scheduled Reminders** (Upcoming / Past / Snoozed). Shows exact notification permission banner or optional Exact Alarm status if user wants minute-level precision.
12. **Ask Recall:** Clean Q&A interface with starter question chips, query input, and grounded **Answer Card** displaying the deterministic answer (e.g., `₹1,485`), confidence indicator, explanation (`Summed/extracted from 1 train booking`), and tappable **Source Evidence Card** that opens Recall Lens scrolled/zoomed to the exact bounding box.
13. **Connected Memories:** Cards representing suggested and accepted activity clusters (e.g., *Shimla Trip — 4 screenshots • Nov 12–15*). Users inspect member screenshots, rename, add/remove items, **Accept**, or **Reject**.
14. **Duplicate Detection & Cleanup (Recall Clean):** Segmented tabs for **Exact Duplicates**, **Near Duplicates**, and **Clutter** (old OTPs/expired passes). Side-by-side comparison shows resolution, file size, and "Keep Best" recommendation. Deletion requires explicit button tap + confirmation dialog (and Android `createDeleteRequest` if removing gallery original).
15. **Privacy & Security:** Biometric App Lock toggle + auto-lock timeout (`Immediate`, `1 min`, `5 min`), Sensitive Search Exclusion toggle, Vault honesty notice (clarifying gallery originals vs Recall index), Clear Search History, and **Delete All Recall Index Data** (double confirmation).
16. **Settings:** Theme (`System`, `Dark`, `Light`), OCR Script status (Latin active, Devanagari active, Bengali unsupported notice), Embedding Model version & Re-index trigger, Demo Dataset load/clear, Storage usage breakdown.
17. **Help, About & Open-Source Licenses:** Offline user guide, explicit capability matrix (OCR-based vs future visual search), ChiSquareX product attribution, privacy commitment summary, and full Apache/MIT/Notice open-source license viewer.

---

## 4. Accessibility & Motion Standards

- **TalkBack:** Every icon button, bounding-box overlay item, and match chip defines `contentDescription` and `Role`; Lens overlay supports linear keyboard/TalkBack traversal over detected text blocks.
- **Touch Targets:** Minimum `48.dp × 48.dp` for all interactive controls.
- **Contrast:** >= 4.5:1 for normal text, >= 3:1 for large text and UI icons across both Light and Dark themes.
- **State Cues:** Never rely solely on color; pair confidence/error states with icons and labels.
- **Reduced Motion:** Query `Settings.Global.ANIMATOR_DURATION_SCALE` / Compose motion preferences; replace animated transitions with instant crossfades when reduced motion is active.
