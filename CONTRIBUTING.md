# Contributing

Thanks for wanting to help. This is a small project, so this is short.

## Before you start

- **Bugs go to Issues, ideas to Discussions.** Feature requests live in
  [Ideas](https://github.com/SimoHypers/limusic-android/discussions/categories/ideas),
  where people can upvote them. Questions go to
  [Q&A](https://github.com/SimoHypers/limusic-android/discussions/categories/q-a).
  Desktop app bugs belong in the [desktop repo](https://github.com/SimoHypers/limusic/issues).
- **Every PR needs an agreed issue first.** Link an issue labelled `accepted`,
  or a bug that has a priority (`p0`, `p1` or `p2`), in the description, for
  example `Closes #123`. PRs without one are closed automatically, so ask on the
  issue or in Ideas before you write any code. A bug fix over 400 changed lines
  needs `accepted` too, so we can agree on the scope first.
- **Two open PRs at a time.** A third is closed automatically. Wait until one of
  yours is reviewed before opening another.
- **Silence for a few days is normal, not a no.**

## Reporting a bug well

Settings -> About -> Report a bug opens the form with your version and phone
filled in, and copies the app log for you to paste. Playback, download and
sign-in bugs are close to impossible to fix without that log. Steps to make it
happen again, and a screen recording for anything visual, help the most.

If a bug is labelled `needs-info`, it is waiting on you. With no reply for three
weeks it closes by itself; comment and it reopens.

A report with nothing to go on (no steps, no version, a one-line "it doesn't
work") is closed with a note asking for a new one through the form. That is not
a no to the bug: a new report with the details gets looked at like any other.

## Getting set up

Needs JDK 21 and the Android SDK. The build and the optional Last.fm keys are in
the [README](README.md#building-from-source).

Gradle needs more memory than its default for this project. If the Kotlin daemon
gets killed mid-build, cap the heaps:

```bash
./gradlew -Dorg.gradle.jvmargs="-Xmx4g -XX:+UseParallelGC" \
  -Pkotlin.daemon.jvmargs=-Xmx3g :androidApp:assembleDebug
```

The first build takes a while; later ones are a few minutes at most. Debug
builds lag by nature, so judge smoothness on a release build.

## Tests

Tests are host tests, one task per module, for example:

```bash
./gradlew :composeApp:testAndroidHostTest
./gradlew :common:testAndroidHostTest
./gradlew :lyricsService:testAndroid
```

Run the tests of every module you touched. None of them need the network.

## Pull requests

- **Target `dev`, not `master`.** Every change lands on `dev` first, and `master`
  only moves when a release is cut from it. Branch from `dev` and pick it as the
  base when you open the PR.
- **Open from a branch, not your fork's `master`.**
- **Changing how the app looks or behaves? Open an issue first.** Describe what
  bothers you, with a screenshot, and wait until we agree on the change before
  writing code. A PR that redesigns a screen unasked will probably be closed.
- **One change per PR.** Unrelated changes in one PR can't be reviewed or merged
  separately.
- **Say why.** The description says what problem it fixes, not only what the
  code does.
- **Say what you tested, and on which phone.** "Played a playlist with shuffle
  on, Pixel 7, Android 15" is worth more than a description of the code. A PR
  that was never run on a phone is closed without a review.
- **Own every line.** You should be able to explain any change in your PR when
  asked. A PR whose code would need rewriting to merge is closed rather than
  fixed up over rounds of review; the issue stays open for another try.
- **Used AI to write the code? Say which model.** AI-assisted PRs are welcome,
  but the description has to name the model that wrote the code (for example
  "Claude Opus 5.5" or "GPT-5"), not just "AI".

## Translations

Use [Weblate](https://hosted.weblate.org/projects/limusic/android/) rather than
editing the XML by hand. English in
`composeApp/src/commonMain/composeResources/values/strings.xml` is the source of
truth; Weblate opens the pull request for the other languages.

## House conventions

- **No text in code.** Every string the user sees is a key in `strings.xml`,
  read with `stringResource`.
- **Colours come from the theme.** The accent is `MaterialTheme.colorScheme.primary`;
  no hardcoded colours. The app has light and dark themes and Material You.
- **Three player styles.** Classic, M3 Expressive and Apple Music, plus the mini
  player. A change to one of them should say what it does to the others.
- **Streams always have a fallback.** Stream resolving tries several YouTube
  clients in turn. Don't add a path that relies on a single one.
- **Never wrap a Media3 `Player.Listener` with Kotlin `by` delegation.** Its
  methods are Java defaults, delegation skips them, and the notification stops
  updating.
- **Never paste a debug log in public.** Debug builds log cookies and signed
  stream links. The log from Report a bug is cleaned first; logcat is not.

## A note on scope

The app talks to YouTube's private API and breaks whenever YouTube changes
something. Anything extraction-related needs to degrade gracefully when a step
fails.
