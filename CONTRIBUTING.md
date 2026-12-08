# Contributing

Thanks for helping improve Snapbug. Issues and pull requests are welcome.

## How this repository works

This repository is a mirror: the Snapbug team develops the SDK together with the closed-source
desktop app, and every change lands here as a sync commit. Pull requests are reviewed here as
usual. Once accepted, we apply them in the main repository and they come back in the next sync,
with your authorship kept as `Co-authored-by`. So a merged PR may show up as part of a
sync commit rather than as your original commit.

## Before you open a pull request

- For anything larger than a small fix, open an issue first so we can agree on the approach.
- Keep the public API stable: every runtime module has a `-no-op` twin with an identical public
  API. Change both together.
- Run the narrowest relevant check, for example:

  ```sh
  cd SnapbugAndroid && ./gradlew test testAndroidHostTest jvmTest :snapbug:wasmJsBrowserTest
  ```

- Wire-protocol changes (`Protocol.kt`) need a matching change in the desktop app, so tell us
  in the PR description.

## Reporting bugs

Use the bug report template. A Snapbug report (`.snapbug` file) of the bug is the best
attachment you can give us.

## Security

Do not open public issues for vulnerabilities — see [SECURITY.md](SECURITY.md).

## License

By contributing, you agree that your contributions are licensed under the
[Apache License 2.0](LICENSE).
