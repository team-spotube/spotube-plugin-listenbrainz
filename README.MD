# ListenBrainz for Spotube

ListenBrainz scrobbling plugin for Spotube. Supports both the official [ListenBrainz](https://listenbrainz.org) server and self-hosted or ListenBrainz-compatible servers (such as Maloja or Koito).

## Features

- **User Token authentication** via an in-app login page (`navigateToHTML`) with live token validation against `/1/validate-token`.
- **Zero website cookie/script permissions** (`cookieDomains = emptyList()`): the plugin never accesses third-party site cookies or runs scripts on external websites.
- **Custom server support**: optionally configure a custom ListenBrainz-compatible API base URL during sign-in.
- **Rich scrobble metadata**: submits `single` listens to `/1/submit-listens` with `artist_name`, `track_name`, `release_name`, `duration_ms`, `media_player`, `submission_client`, and mapped `music_service` / `music_service_name`.
- **Update checks**: checks GitHub releases for newer plugin versions.

## Build & Test

```bash
./gradlew :spotube_plugin_listenbrainz:jvmTest
./gradlew :spotube_plugin_listenbrainz:jsBrowserDistribution
./gradlew :spotube_plugin_listenbrainz:packageDevelopmentPlugin
```

## License

See [LICENSE](LICENSE).
