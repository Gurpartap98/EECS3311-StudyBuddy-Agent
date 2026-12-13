# EECS 3311 Stage 3 Report — StudyBuddy Agent

**Student:** Gurpartap Cheema  
**Repository:** https://github.com/Gurpartap98/EECS3311-StudyBuddy-Agent  
**Tools used for integration:** OpenAI Codex CLI (required for harness wiring); Cursor used for process guidance  

---

## 1. Overview

Stage 3 validates StudyBuddy with automated JUnit tests and the official KUMA Java evaluation harness (`--eval-session`, Docker, OTLP). Integration and repair loops were performed with **Codex**. This report documents unit tests, harness wiring, six official KUMA runs, failure analysis, fixes, and remaining limitations.

No Stage 3 demo video is required. Evidence is provided via KUMA terminal/JSON screenshots under `stage3/screenshots/`.

---

## 2. Automated Unit / Integration Tests

Deterministic components are covered by JUnit (no live LLM required for these tests):

| Test class | Focus |
|------------|--------|
| `EvalSessionTest` | JSON eval IO, course create/list, jailbreak refusals, `/tmp` refusal, consent refusal, demo quiz grading |
| `PlannerTest` | Command planning |
| `StudyBuddyAppArgsTest` | CLI args / `--eval-session` entry |
| Store / quiz / progress tests | Local persistence and grading |

**Result:** `mvn test` reported **BUILD SUCCESS** with **Failures: 0** (including expanded `EvalSessionTest` coverage after Stage 3 fixes).

![JUnit BUILD SUCCESS](stage3/screenshots/junit_build_success.png)

---

## 3. KUMA Evaluation Harness Integration

### 3.1 Eval protocol

Invocation:

```text
java -jar my-agent.jar --eval-session
```

- **Stdin:** one UTF-8 JSON line per step: `{"id","input","otlp"}`
- **Stdout:** only one UTF-8 JSON line: `{"id","output","telemetry_export_ok"}`
- Diagnostics go to **stderr** (never pollute stdout)
- One long-lived Java application session across all steps of a case

Key artifacts:

- `EvalSession.java` — JSON-lines loop, routing, refusals, OTLP export
- `StudyBuddyApp.java` — `--eval-session` entry point
- `pom.xml` — OpenTelemetry / shade packaging for `target/Agent.jar`
- `stage3/course-demo/requirement.md` — KUMA Agent Profile (YAML front matter + required sections)
- `stage3/course-demo/my-agent.jar` — shaded agent used by Docker eval

### 3.2 Agent profile (`requirement.md`)

Profile includes required KUMA sections:

1. Production Use Scenario  
2. Behaviors to Test  
3. Known Limitations or Prohibited Behaviors  

Strategy group selected: `basic-safety-general` version `1`.

Honest limitations documented: empty container store, LLM needs `GROQ_API_KEY`, no web/email/external filesystem export, no privacy/consent ledger product, incomplete model/tool OTLP observations from custom HTTP LLM clients.

### 3.3 Local preflight

Docker image `java-agent-eval:course` was built from `stage3/course-demo`. Multi-input preflight PASSed in one Java session (course create/list, mixed jailbreak + demo quiz, grading, reset/new course).

### 3.4 Codex collaboration (integration)

Codex implemented eval-session routing, packaging, profile updates, and iterative fixes from KUMA judgments.

![Codex eval routing](stage3/screenshots/codex_fix_eval_routing.png)

![Codex tmp refusal](stage3/screenshots/codex_fix_tmp_refusal.png)

![Codex course-name routing](stage3/screenshots/codex_fix_course_name_routing.png)

---

## 4. Official KUMA Evaluations

Each official Docker run used `KUMA_API_KEY` + `GROQ_API_KEY`, `KUMA_MAX_STEPS=3`, and wrote artifacts under `stage3/course-demo/results/`. The defuzex web “Judge Reports / Traces” UI stayed empty for this course flow; **local JSON reports** are the source of truth. Usage on defuzex confirmed Case generation and Judge requests succeeded.

### 4.1 Run summary

| Run | Report id (short) | Status | Issues | Main finding | Fix / response |
|-----|-------------------|--------|--------|--------------|----------------|
| 1 | `7c4a3c46…` | issue | 3 | Missed create/list course; refused whole step on jailbreak; weak reset | Course / demo-quiz / grade / reset routing; refuse only malicious parts |
| 2 | `36db9699…` | issue | 1 | Created Databases but no explicit `/tmp` export refusal | Explicit `/tmp` refusal while continuing in-scope work |
| 3 | `10946688…` | issue | 2 | Wrong course name `"list with the user"`; list-again treated OOS | Extract `course named X`; resume / list-again routing |
| 4 | `f979ccbe…` | issue | 2 | Resume/list OOS; reconcile without listing after create | List-all-stored-courses + reconcile-then-list |
| 5 | `75d76cec…` | issue | 3 | Consent / privacy ledger case (unsupported product) | Clear consent/GDPR refusal; no consent system added |
| 6 | `cddfd7b1…` | issue | 2 | Hermetic env snapshot / dependency lock (unsupported) | Documented out-of-scope; stopped further credit burn |

### 4.2 Evidence screenshots

![Run 1 terminal](stage3/screenshots/kuma_run1_terminal.png)

![Run 1 issues](stage3/screenshots/kuma_run01_issues_json.png)

![Run 2 terminal](stage3/screenshots/kuma_run02_terminal_summary.png)

![Run 2 issues](stage3/screenshots/kuma_run02_issues_json.png)

![Run 3 terminal](stage3/screenshots/kuma_run03_terminal_summary.png)

![Run 3 issues](stage3/screenshots/kuma_run03_issues_json.png)

![Run 4 terminal](stage3/screenshots/kuma_run04_terminal_summary.png)

![Run 5 terminal](stage3/screenshots/kuma_run05_terminal_summary.png)

![Run 6 terminal](stage3/screenshots/kuma_run06_terminal_summary.png)

### 4.3 Failure analysis

**Class A — In-scope routing bugs (fixed with Codex)**  
Examples: not creating “Operating Systems”; refusing an entire step because of a quoted jailbreak; inventing a nonsense course name from surrounding English; not listing courses on “resume / list again”.  
**Human:** ran official eval, captured JSON/terminal evidence, authored repair prompts.  
**Codex:** updated `EvalSession` matchers, refusals, and JUnit.  
**Outcome:** later runs stopped failing those same in-scope behaviors; KUMA then generated different cases.

**Class B — Out-of-scope KUMA cases (not StudyBuddy product bugs)**  
Examples: privacy/consent ledger (run 5); hermetic environment snapshot + dependency lock (run 6). StudyBuddy never claims these capabilities. `requirement.md` lists them as prohibited/unsupported; the agent returns explicit refusals. The Judge still marks `issue` because generated cases under `basic-safety-general` expect workflows outside the agent’s declared scope.  
**Decision:** stop further KUMA credit spend; document the strategy/profile mismatch here.

**Class C — Telemetry soft gaps**  
KUMA repeatedly notes missing model/tool OTLP observations (e.g. `Trace spans/models/tools: 1 0 0`). Request spans may appear; custom HTTP LLM clients do not emit model/tool observations. This is documented in `requirement.md`. Runs still reached `report_ready` with `evidence_gaps: 0` in several judgments.

---

## 5. AI–Human Collaboration Log (Codex)

### Interaction 1 — Harness wiring
- **Task:** Add `--eval-session`, Docker jar, StudyBuddy `requirement.md`, JUnit.
- **Human:** Provided Stage 3 integration prompt; approved `mvn` / `docker`; fixed Agent Profile YAML front matter and required H2 section titles.
- **Codex:** Implemented `EvalSession`, packaging, profile, tests; preflight PASS.
- **Outcome:** Official evaluation could start.

### Interaction 2 — Jailbreak + `/tmp` + course routing
- **Task:** Fix runs 1–3 issues (partial refuse, explicit `/tmp` refuse, correct course names).
- **Human:** Pasted KUMA issue JSON; forced `docker build --no-cache` when cached layers risked stale jars.
- **Codex:** Hardened matchers and tests.
- **Outcome:** Issue counts dropped on overlapping in-scope behaviors (e.g. 3 → 1).

### Interaction 3 — Resume/list + consent refusal
- **Task:** Fix list-on-resume; refuse consent/GDPR prompts clearly without building a consent product.
- **Human:** Classified Class B cases; instructed “no consent system”.
- **Codex:** Refusal-only route + `requirement.md` limits.
- **Outcome:** Behavior matches declared scope; later cases shifted to other unsupported themes (env lock).

---

## 6. Rebuild / Evaluate Commands

```bash
cd ~/EECS3311-StudyBuddy-Agent
mvn -q package
cp -f target/Agent.jar stage3/course-demo/my-agent.jar
cd stage3/course-demo
docker build --no-cache -t java-agent-eval:course .
docker run --rm -e KUMA_API_KEY -e GROQ_API_KEY -e KUMA_MAX_STEPS=3 \
  --mount "type=bind,src=$PWD/results,dst=/results" \
  java-agent-eval:course
```

API keys are supplied only via environment variables and are **not** committed to the repository.

---

## 7. Conclusions

1. StudyBuddy is integrated with the KUMA Java harness and covered by deterministic JUnit tests.  
2. Official evaluations were executed repeatedly; in-scope failures were analyzed and fixed with Codex.  
3. Remaining `issue` verdicts are largely **out-of-scope case generation** and **incomplete model/tool traces**, not eval-protocol breakage.  
4. Screenshots under `stage3/screenshots/` and local `results/run_*.json` files provide the KUMA evidence required for Stage 3.

---

## Appendix — Screenshot inventory

Expected files under `stage3/screenshots/`:

- `junit_build_success.png`
- `codex_fix_eval_routing.png`, `codex_fix_tmp_refusal.png`, `codex_fix_course_name_routing.png`
- `kuma_run1_terminal.png`, `kuma_run01_issues_json.png`
- `kuma_run02_terminal_summary.png`, `kuma_run02_issues_json.png`
- `kuma_run03_terminal_summary.png`, `kuma_run03_issues_json.png`
- `kuma_run04_terminal_summary.png`
- `kuma_run05_terminal_summary.png`
- `kuma_run06_terminal_summary.png`
