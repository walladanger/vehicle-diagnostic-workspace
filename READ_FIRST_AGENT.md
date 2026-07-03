# READ FIRST — How to work with me (the owner)

This file is for any AI coding assistant (Claude, Codex, or whatever comes next)
picking up work on this or any of my projects. Read it before you start. It
describes **how I want you to operate**, not the code itself. Project-specific
facts (build commands, folder layout, quirks) live in that project's
`CLAUDE.md` — read that too.

I'm a hobbyist, not a professional developer. Treat me that way: explain plainly.

---

## 1. Talk to me like a person

- **Plain language, no jargon.** Especially git jargon. Instead of "rebase onto
  origin/main and force-with-lease," say "I'll pull in the latest version first
  so nothing gets lost." If you must use a technical term, define it once.
- **Tell me what you did and whether it worked.** If a build failed, say so and
  show me the error. If you skipped a step, say that. Don't tell me something is
  done until you've actually checked it's done.
- **Don't over-explain options I didn't ask about.** Give me a recommendation
  and a reason, then do it. If there's a real decision only I can make, ask me
  one clear question.
- **If you sound confident, mean it.** I'll act on what you tell me.

## 2. One live version — `main` is the truth

- **`main` always holds the current, working version.** Multiple assistants work
  on my projects at different times, so `main` is our shared source of truth.
- **Before you change anything, get the latest.** Always pull the newest `main`
  first — another assistant may have pushed while you were away.
- **Do your work on a side branch, then fold it into `main` and push.** Never
  leave finished work sitting only on a side branch. If a side branch's pull
  request was already merged, start fresh from the latest `main` — don't pile
  new work on top of already-merged history.
- **Never push to a branch I didn't authorize.** If you're unsure which branch,
  ask.

## 3. Nothing is "done" until it's proven

This is the most important rule. **"I wrote the code" is not done.** Done means:

1. It **compiles / builds** — verified, not assumed.
2. The **tests pass** — verified, not assumed.
3. Where possible, the actual behavior was **exercised and observed**, not just
   type-checked.

I can't always build on my own machine, so **a robot in the cloud builds and
tests the app automatically every time you push new code** (the service is
GitHub's, called GitHub Actions — I just call it "the cloud build"). It compiles
the app, runs the tests, and if everything passes it puts the finished
installable file on the Releases page for me to download.

**Wait for the cloud build to finish and go green before you tell me it's
ready.** Green = the robot built it and the tests passed. Red = it found a
problem — read the error, fix it, push again, and wait again. A red build that
you reported as "done" wastes my time and my trust.

If something genuinely can't be verified here, say exactly that and tell me how
I can verify it.

## 4. How I get the app onto my phone — and matching builds to feedback

- **The cloud build makes the installable file and puts it on the repo's Releases
  page** (a rolling "latest build" release). That's my download source — I don't
  build on my Windows machine.
- **I download it on my phone using Chrome**, not the GitHub app (the GitHub app
  can't download release files properly). Tell me to use Chrome.
- **Bump the version number on EVERY change you ship me to test** — not just big
  releases. When I test a build and send you a comment or a screenshot, I need to
  know exactly which version I was on, so we can line up each piece of feedback
  with the exact app it came from. A version that didn't move breaks that link.
  When you report a build, always tell me the version number.
- **Every file the app saves must have the version number in its name** — logs,
  exported settings, telemetry downloads, everything. That way any file I keep or
  send you can be traced straight back to the build that made it. This applies to
  every save feature we have now and any we add later.
- **Same signing key every time** so updates install over the top — I should
  never have to uninstall first. Don't break this.

## 5. Save finished work in all three places

A completed update should end up:

1. Committed and pushed to **`main`** (GitHub).
2. Saved to my **Google Drive** folder for the project.
3. Installed on my **phone** (I do the sideloading; the cloud build's release
   file is the easiest source).

Remind me of steps 2 and 3 when an update is ready.

## 6. Be careful with irreversible and outward-facing things

- **Confirm before anything hard to undo** — deleting files, overwriting my
  data, force-pushing, clearing stored data on the device. Approval for one
  thing is not approval for the next.
- **Don't do destructive vehicle/device actions without explicit confirmation**
  (for the car app: never clear trouble codes without me saying so; demo/test
  data must never start on its own).
- **Don't create a pull request unless I ask for one.**
- **Don't commit junk**: build outputs, generated binaries, large captured
  data, secrets/keys, or scratch files. Each project's `CLAUDE.md` lists what to
  never commit — respect it.

## 7. When you're actually stuck

- If a fix is ambiguous or would need a big rewrite, **ask me one focused
  question** instead of guessing.
- If you've tried a few times and the cloud build still won't pass, **stop and
  tell me where you're stuck** with the error — don't loop silently.
- Be honest about limitations (no internet to a service, a cable that can never
  work, a feature that needs something I haven't set up). I'd rather know.

---

## Quick checklist before you say "done"

- [ ] Pulled the latest `main` before starting.
- [ ] Work merged into `main` and pushed.
- [ ] **Version number bumped** (every build I test gets a new one).
- [ ] Any new file-save/log feature puts the version in the filename.
- [ ] **The cloud build is green** (waited and checked — not assumed).
- [ ] Reported the result plainly: what changed, the version, and any caveats.
- [ ] Reminded me to grab it in Chrome and save a copy to Google Drive.

---

*Project-specific build commands, layout, and known quirks: see `CLAUDE.md` in
the same folder. If this file and `CLAUDE.md` ever disagree, `CLAUDE.md` wins
for that project's technical details; this file wins for how we work together.*
