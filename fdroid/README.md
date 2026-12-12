# F-Droid packaging preparation

Patram is not yet included in F-Droid. This directory contains a candidate build recipe for review, not an accepted F-Droid listing.

## Listing metadata

The upstream listing is under fastlane/metadata/android/en-US/. It includes title, short/full descriptions, a version-code changelog, icon and two genuine phone screenshots. See ASSETS.md for provenance.

## Candidate build recipe

Copy metadata/com.patram.pdf.yml from this directory into a checkout of fdroiddata. The recipe targets the v1.3.0 tag (version code 39) and the app Gradle module. No signing passwords, private key or external account are required to compile an unsigned release.

Binaries and AllowedAPKSigningKeys request verification against the upstream signed APK. The listed SHA-256 fingerprint is public certificate data, not a secret key. This approach is intended to retain update compatibility with the GitHub APK, but reproducibility has NOT been verified. Do not claim signature compatibility through F-Droid until this check passes. If it fails, investigate the byte differences and build tool versions rather than removing the check without discussing the signing consequences.

The v1.2.5 release includes the listing, attribution, Gradle checksum and release dependency check. Earlier release tags have not been rewritten.

## Validation and remaining submission steps

On an appropriate Linux F-Droid build environment, run:

```sh
fdroid readmeta
fdroid lint com.patram.pdf
fdroid build --test com.patram.pdf:38
```

Use F-Droid's official build environment and verification/publishing tools to check the upstream APK match. A GitHub Gradle build or metadata lint alone is not a substitute for F-Droid's scanner, isolated build and reproducibility checks.

This Windows workspace has no installed Linux distribution or Docker; the isolated F-Droid build has not been run here. The added F-Droid metadata workflow runs fdroid lint on GitHub and checks listing files. Its result must be reviewed.

Before requesting inclusion:
- Confirm asset rights, including the embedded payment mark in the QR; see ASSETS.md.
- Validate all transitive dependency licenses and source availability with F-Droid tooling.
- Explain the app's age and actual existing users under the current inclusion policy; do not invent usage figures.
- Fork fdroiddata and submit this recipe via a merge request, or open a Request for Packaging and link this preparation.
- Respond to reviewer feedback on request #4898; inclusion remains pending.

Sources:
- https://f-droid.org/docs/Submitting_to_F-Droid_Quick_Start_Guide/
- https://f-droid.org/docs/Inclusion_Policy/
- https://f-droid.org/docs/Build_Metadata_Reference/
- https://f-droid.org/docs/Reproducible_Builds/

## Packaging request and automated dependency findings

Packaging request: https://gitlab.com/fdroid/rfp/-/work_items/4898

On 2026-11-29 the bot flagged OpenCensus API 0.31.0 and proto 0.2.0 in
its broad Gradle dependency inventory. The published Maven POM for
com.google.testing.platform:core:0.0.9-alpha03 declares both libraries;
com.google.testing.platform:launcher:0.0.9-alpha03 also declares the proto.
These are Android host-side test tooling, not Patram implementation libraries.

The resolved releaseRuntimeClasspath was checked locally with Gradle 8.13
and AGP 8.13.2 and contains neither library. The resolved root buildscript
classpath also contains neither library. The bot inventory includes additional
Android test tooling beyond those two resolved configurations. This distinction
does not waive F-Droid's independent scanner or licensing review.

Reproduce the release graph check:

```sh
./gradlew :app:dependencies --configuration releaseRuntimeClasspath
./gradlew :app:verifyReleaseDependencyPolicy
./gradlew buildEnvironment
```

The dependency policy task fails if any io.opencensus artifact enters the
release runtime graph; Android CI runs it before building. No scanner findings
are suppressed and no Android test tooling dependencies are forcibly excluded.

The wrapper now pins Gradle 8.13's official binary distribution SHA-256:
20f1b1176237254a6fc204d8434196fa11a4cfb387567519c61556e8710aed78.
The local Gradle distribution ZIP was independently hashed and matches it.
These packaging changes are included in v1.2.5. The earlier v1.2.4 tag and APK remain unchanged.

Evidence:
- https://dl.google.com/dl/android/maven2/com/google/testing/platform/core/0.0.9-alpha03/core-0.0.9-alpha03.pom
- https://dl.google.com/dl/android/maven2/com/google/testing/platform/launcher/0.0.9-alpha03/launcher-0.0.9-alpha03.pom
- https://services.gradle.org/distributions/gradle-8.13-bin.zip.sha256

## Submitted packaging review and independent verification

The previous packaging merge request was closed on December 4, 2026. See
https://gitlab.com/fdroid/fdroiddata/-/merge_requests/60543 and related
request #4898. The submitted recipe pins the full v1.2.5 release commit
4f91dc916b0c18a748a5e10325b5d48769e1da37 and uses the upstream Fastlane listing.

Independent upstream verification on GitHub Ubuntu 24.04 passed on 2026-12-04:
https://github.com/NINAVIX/patram/actions/runs/47274233234

The job rebuilt the exact release commit with JDK 21, verified the published
APK hash and signing certificate, and successfully compared the unsigned Linux
rebuild with the signed release using apksigcopier. The binary class and extra
signing-block scan with fdroidserver 2.4.6 also passed. Reports and the unsigned
rebuild are in the workflow artifact.

This does not replace the official F-Droid buildserver, source/dependency review,
asset-rights review or inclusion decision. GitLab blocked fork pipelines before
jobs ran and requested account verification. Following the F-Droid new-app MR
template, maintainers have been asked to trigger upstream CI; no phone/card
information or payment was submitted. The reviewer requested the full template and more than three months of maintenance.
