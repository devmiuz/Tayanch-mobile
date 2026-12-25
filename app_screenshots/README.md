# app_screenshots — diploma figure captures

Device captures (1080×2400, Pixel-class AVD `emulator-5554`) of the **current Tayanch
mobile app**, named by the `APP_SCREENSHOT` placeholder index in
`Ismoilov Muxtorjon Isroiljon o'g'li.docx`. Drop each file into the matching
`[ APP_SCREENSHOT → N-rasm … ]` slot.

## Placeholder → file map

| rasm | Caption (short) | File | Screen / state |
|------|-----------------|------|----------------|
| 2.1  | Auth / secure login | `2.1_auth_login.png` | AuthScreen, login tab |
| 2.2  | Bottom navigation | `2.2_bottom_navigation.png` | MainScaffold nav bar (Home·Jobs·Career·Profile) + FAB |
| 2.3  | "Asosiy" + vacancies | `2.3_jobs_list.png` | JobsScreen list |
| 2.4  | 1v1 Arena + evaluation hub | `2.4_arena_hub.png` | CareerScreen (arena unlocked, mock-interview, assignments) |
| 2.5  | Roadmap | `2.5_roadmap.png` | HomeScreen roadmap |
| 2.6  | Profile section | `2.6_profile.png` | ProfileScreen (top: identity, AI, velocity, badges) |
| 2.7  | Vacancy detail | `2.7_vacancy_detail.png` | JobDetailScreen |
| 2.9  | Main vacancies window | `2.9_jobs_main.png` | JobsScreen (= 2.3) |
| 2.10 | Vacancy/company search | `2.10_jobs_search.png` | JobsScreen, query typed |
| 2.11 | Detail + apply | `2.11_vacancy_applied.png` | JobDetailScreen, "Ariza topshirildi ✓" |
| 2.12 | Categories selection | `2.12_onboarding_majors.png`, `2.12_onboarding_categories.png` | OnboardingScreen (major list / major+interests+salary) |
| 2.13 | Arena opponent search | `2.13_arena_searching.png` | BattleScreen matchmaking (Loading) |
| 2.14 | Arena live Q&A | `2.14_arena_battle.png` | BattleScreen active round |
| 2.15 | Roadmap window | `2.15_roadmap.png` | HomeScreen (= 2.5) |
| 2.16 | Flashcards | `2.16_flashcards.png` | FlashcardScreen (question side) |
| 2.17 | Profile + rating | `2.17_profile_leaderboard.png` | ProfileScreen scrolled to leaderboard |
| 2.18 | Resume / portfolio edit | `2.18_resume.png` | ResumeScreen |
| 2.22 | Mock interview (Agora) | `2.22_interview.png` | InterviewScreen (layout-only video room) |
| 3.2  | FLAG_SECURE blocked | `3.2_flag_secure_blocked.png` | Real black frame from `screencap` on a FLAG_SECURE screen |
| 3.3  | Login success → dashboard | `3.3_login_dashboard.png` | Post-login HomeScreen (= 2.5) |
| 3.4  | Login validation + no-network | `3.4_login_network_error.png` | AuthScreen with "Failed to connect" error |
| 3.5  | Password reset (OTP) | `3.5_otp_send.png`, `3.5_otp_verify.png` | OtpScreen, both phases |
| 3.6  | Register | `3.6_register.png` | AuthScreen register tab (password-strength bar) |
| 3.10 | Arena live competition | `3.10_arena_battle.png` | BattleScreen (= 2.14) |
| 3.11 | Search + category filter | `3.11_jobs_filter.png` | JobsScreen, category selected |
| 3.12 | Vacancy detail + apply | `3.12_vacancy_apply.png` | JobDetailScreen (= 2.7) |
| 3.13 | Mock interview video | `3.13_interview.png` | InterviewScreen (= 2.22) |
| 3.14 | Offline error state | `3.14_offline_error.png` | StateContent error (ErrorBox + retry) |

### Supplementary (referenced in Ch. 3 testing prose, no placeholder)
- `extra_content_article.png` — ContentScreen reading view (proof-of-presence timer)
- `extra_content_forfeit_dialog.png` — leave-while-reading forfeit dialog
- `extra_quiz.png` — QuizScreen active question

## NOT captured — these are the React "Tayanch Evaluator" web-portal, not in this repo
`2.8`, `2.19`, `2.20`, `2.21`, `3.7`, `3.8`, `3.9`. The mobile app cannot produce
them; they need the (still-TODO) employer web frontend. Existing `screenshots/*-rasm.png`
placeholder images cover these slots.

## Capture notes
- **3.2** is a genuine black frame: this AVD honours `FLAG_SECURE`, so `adb screencap`
  on AuthScreen/BattleScreen/QuizScreen/InterviewScreen returns black — exactly the
  point being illustrated.
- To capture the *real content* of those same FLAG_SECURE screens, FLAG_SECURE was
  temporarily disabled, captured, then **reverted** (`SecureScreen.kt` is back to
  original — verified clean).
- **3.4 / 3.14** were captured with `USE_REAL_BACKEND=true` (server unreachable →
  authentic `ConnectException`), then reverted. The app shows the raw exception text
  ("Failed to connect to /10.0.2.2:8000"); it is not yet localised to the thesis's
  "Tarmoq bilan aloqa yo'q" string.
- The bottom-nav order in the app is **Home → Jobs → Career → Profile** (learning-first),
  which differs from the doc's "Vacancies-first" narrative for 2.2.
