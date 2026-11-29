# F-Droid packaging preparation

Patram is not yet included in F-Droid. This directory contains a candidate build recipe for review, not an accepted F-Droid listing.

## Listing metadata

The upstream listing is under fastlane/metadata/android/en-US/. It includes title, short/full descriptions, a version-code changelog, icon and two genuine phone screenshots. See ASSETS.md for provenance.

## Candidate build recipe

Copy metadata/com.patram.pdf.yml from this directory into a checkout of fdroiddata. The recipe targets the existing v1.2.4 tag (version code 37) and the app Gradle module. No signing passwords, private key or external account are required to compile an unsigned release.

Binaries and AllowedAPKSigningKeys request verification against the upstream signed APK. The listed SHA-256 fingerprint is public certificate data, not a secret key. This approach is intended to retain update compatibility with the GitHub APK, but reproducibility has NOT been verified. Do not claim signature compatibility through F-Droid until this check passes. If it fails, investigate the byte differences and build tool versions rather than removing the check without discussing the signing consequences.

The existing tag is not rewritten by this preparation. Listing/attribution additions on main must be included in a future release tag if a reviewer needs them in the exact release checkout.

## Validation and remaining submission steps

On an appropriate Linux F-Droid build environment, run:

```sh
fdroid readmeta
fdroid lint com.patram.pdf
fdroid build --test com.patram.pdf:37
```

Use F-Droid's official build environment and verification/publishing tools to check the upstream APK match. A GitHub Gradle build or metadata lint alone is not a substitute for F-Droid's scanner, isolated build and reproducibility checks.

This Windows workspace has no installed Linux distribution or Docker; the isolated F-Droid build has not been run here. The added F-Droid metadata workflow runs fdroid lint on GitHub and checks listing files. Its result must be reviewed.

Before requesting inclusion:
- Confirm asset rights, including the embedded payment mark in the QR; see ASSETS.md.
- Validate all transitive dependency licenses and source availability with F-Droid tooling.
- Explain the app's age and actual existing users under the current inclusion policy; do not invent usage figures.
- Fork fdroiddata and submit this recipe via a merge request, or open a Request for Packaging and link this preparation.
- Respond to reviewer feedback. No F-Droid submission has been made by these changes.

Sources:
- https://f-droid.org/docs/Submitting_to_F-Droid_Quick_Start_Guide/
- https://f-droid.org/docs/Inclusion_Policy/
- https://f-droid.org/docs/Build_Metadata_Reference/
- https://f-droid.org/docs/Reproducible_Builds/

