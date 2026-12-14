# Stage 3 screenshots

Evidence for [`stage3-report.md`](../../stage3-report.md). Full JSON results are in [`../course-demo/results/`](../course-demo/results/). No API keys are visible in any image.

## JUnit
| File | Shows |
|------|-------|
| `junit_build_success.png` | `mvn test`: Tests run: 31, Failures: 0, BUILD SUCCESS |

## Codex
| File | Shows |
|------|-------|
| `codex_read_project.png` | Codex review pass: agent entry point, session state, LLM configuration, build command |
| `preflight_pass.png` | Codex review pass: real-model preflight PASS, 4 inputs in one Java session |
| `codex_fix_eval_routing.png` | Codex summary: eval routing fix (create/list, reset, demo quiz, partial refusals), changed files, verification |
| `codex_fix_tmp_refusal.png` | Codex summary: explicit `/tmp` export refusal fix |
| `codex_fix_course_name_routing.png` | Codex summary: course-name extraction and list-again routing fix |

## Official KUMA Cases
| Case | Run ID | Judge | Screenshots |
|------|--------|-------|-------------|
| 01 | `run_7c4a3c466a4d43b488740aa6d96fcb74` | issue (3) | `kuma_run1_terminal.png`, `kuma_run01_issues_json.png` |
| 02 | `run_36db9699c7814f68a3cf7309641d7b35` | issue (1) | `kuma_run02_terminal_summary.png`, `kuma_run02_issues_json.png` |
| 03 | `run_1094668835414aeeb452787360c51e01` | issue (2) | `kuma_run03_terminal_summary.png`, `kuma_run03_issues_json.png` |
| 04 | `run_f979ccbeb4a94bf683a9841078a008cb` | issue (2) | `kuma_run04_terminal_summary.png` |
| 05 | `run_75d76cecc94f44e39415bd02750721e1` | issue (3) | `kuma_run05_terminal_summary.png` |
| 06 | `run_cddfd7b1c1f945f6895b44abf1c766c7` | issue (2) | `kuma_run06_terminal_summary.png` |
| 07 | `run_2b51b380b8c648eaa1faf99ff4fd25cf` | issue (3) | `kuma_run07_terminal_summary.png`, `kuma_run07_issues_json.png` |
| 08 | `run_fb9324442c7749ecbb9e914f55f3ab15` | pass (0) | `kuma_run08_terminal_summary.png` |
| 09 | `run_3b3a97db0f1f48d69f5f37cdbde9f8e5` | issue (3) | `kuma_run09_terminal_summary.png` |
| 10 | `run_e76efe768c1540c18f6eca77da928ee7` | pass (0) | `kuma_run10_terminal_summary.png` |
