# Working rules (learned on RoninLink, Nov–Dec 2026)

Project-independent rules for coding sessions with Claude. Copy this file into a new project's `CLAUDE.md` (or link
it) and keep it short: every rule below cost a broken release once.

## 1. Before writing code
1. **Prove the cause.** Quote the log line or code that shows it. No "probably" fixes: a guessed fix ships twice.
2. **Plan, then build.** A short numbered plan; build only after the user says go. Put related fixes into one release
   instead of one release per small change.
3. **Read the whole path, not the diff.** Follow the feature from its entry point to the screen/output, and check what
   else uses the same state (a new option must not silently switch off an old one).

## 2. UI work
4. **The approved mockup is the spec.** Before saying a page "matches", list every element of the mockup (title,
   cards, rows, buttons, order) and find each one in the code. Rebuild the page; never put a new header over the old
   content.
5. **Shared building blocks.** Buttons, fields, rows, sliders and section labels live in one file. Change the block
   once and every page follows. Replace framework widgets everywhere in one scripted pass, then grep for leftovers.
6. **Nothing heavy while drawing.** System lists, IPC, files and network go to a background task, and the screen fills
   in when they arrive. Measure: log slow frames per screen.
7. **See it before shipping.** Render the screens (screenshot tests in CI, or the user's screenshots) and compare
   them with the mockup. If you could not see it, say "not checked on a device".
8. **Judge speed on a release build.** Debug builds of UI frameworks are several times slower.

## 3. Reliability (apps that run unattended)
9. Guard every system entry point (services, receivers, callbacks): catch, log, recover. Keep a kill switch for any
   background feature.
10. New connection or session = fresh state. Never compare against a value from the last session.
11. Think about restarts, updates and process death, not only the normal start.
12. One source per setting. If remote config can override a default, change both or neither.
13. Two processes share no in-memory settings; anything both read lives in a file.
14. Signals to a user must be distinct: change (blink, pulse, sound), not a look that resembles the normal state.

## 4. Verifying and reporting
15. "CI passed" means it compiles and the unit tests pass, nothing more. Name what was not exercised.
16. Replay real data before a release (logs, recordings) and read the output as the user would see it.
17. Report in three parts: what changed, what is not verified, what the user should test. No recap.

## 5. Spending tokens well
18. Short replies. No restating the plan or the summary back to the user.
19. Investigate once, write down the findings (CLAUDE.md), and don't re-read files already understood.
20. Mechanical edits across many files: one script, then one review pass.
21. Pick effort by task: high for root causes and design, lower for mechanical edits. Missed details usually come
    from skipped checks (rules 4, 7, 15), not from the model.
