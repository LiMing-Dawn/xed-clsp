# Xed 3.5.1 extension scanner notes

Observed on Xed 3.5.1 (114), commit add7bc55. The user reports a crash during the installation security scan. No crash stack trace is available, so the exact cause remains unconfirmed.

The host scans every DEX class and instruction reference, applying a linear list of API rules per reference. Distinct references yield distinct findings even when the displayed category, method and message coincide. The report dialog uses a vertically scrolling Column and eagerly composes every finding.

Relevant host source:
- [ExtensionScanner.kt](https://github.com/Xed-Editor/Xed-Editor/blob/add7bc55/features/extensions/src/main/java/com/rk/extension/scanner/ExtensionScanner.kt)
- [SuspiciousApiRule.kt](https://github.com/Xed-Editor/Xed-Editor/blob/add7bc55/features/extensions/src/main/java/com/rk/extension/scanner/SuspiciousApiRule.kt)
- [ExtensionScanReportDialog.kt](https://github.com/Xed-Editor/Xed-Editor/blob/add7bc55/features/extensions/src/main/java/com/rk/extension/ui/ExtensionScanReportDialog.kt)

Recommended host changes: index rules by exact class/member signature, preserving all matching rules; render the full findings list lazily with LazyColumn and stable row keys. Do not skip classes, instructions, restricted API rules or findings. Keep installation blocking semantics unchanged. Profile scan time and peak memory separately from dialog rendering.

The current CLSP 1.0.0 development build shrinks unused dependency code without obfuscation or optimizer transformations. TAR/XZ readers and extension code are retained. Network and process findings remain expected; no scanner behavior is changed. An Android logcat crash stack and host fix may still be needed if the problem recurs.
