# R5 Cloud Firebase Test Report

## Status: not started

Production testing is blocked until the separately required production Rules/index approval and approval for production test-data writes. No production deployment, database write, Auth change, account login, billing change or cloud screenshot occurred.

- Local Firebase config and google-services configuration identify project scpd-group08.
- Emulator mode is an opt-in Gradle property that routes Auth and Firestore locally. The default build configuration is cloud-configured, but no cloud-connected workflow was launched to avoid accidental production writes.
- The Firebase CLI attempt to retrieve deployed Rules failed. Available CLI commands do not provide a direct Firestore Rules get operation. Local firestore.rules and firestore.rules.backup differ substantially; neither is asserted to match production.
- None of the four production accounts was used. No credentials were written to files or screenshots.
- Cloud screenshot count: 0. Local screenshots remain at test-evidence/R5/screenshots.

## Required before cloud testing

1. Provide the exact current production Firestore Rules export or an authorized read-only retrieval path.
2. Provide/document the current production index configuration.
3. Provide Git metadata/current branch or a complete Git working checkout for baseline and teammate-change review.
4. Review and merge Rules against the production version, then run local security and regression tests. Deployment remains blocked pending explicit approval.
5. Separately approve a production test-data plan before any live account workflow that writes data.

## No cloud results claimed

No live points credit, reversal, appeal, cross-device synchronization, teammate regression or production role check has been performed. This report records a blocked phase, not a successful cloud test.
