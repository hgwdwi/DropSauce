# RC20 QA round 4 — executed host bundle tests

Candidate remains 0722dc050d0163518720092a648e03f6fcab3d0b. QA source copies were independently verified with git hash-object against these repository blobs before execution:

- verify_rc20_upgrade.py: 181269d16d831b95db131347cc10c37a45377b7c
- prepare_rc20_device_acceptance.py: 7d23acbb0d99db986dbc5acac9065facadb38cb3
- test_rc20_acceptance_bundle.py: 9554a5ecebd72bc9a5e511196afb55b0ff2eac37

Executed python test_rc20_acceptance_bundle.py: 7/7 PASS (0.015 seconds in host environment). Executed python verify_rc20_upgrade.py --self-test: PASS.

Actual test methods:
- test_actual_certificate_mismatch_is_rejected: ok
- test_actual_package_mismatch_is_rejected: ok
- test_changed_apk_is_rejected_before_inspection: ok
- test_duplicate_or_traversal_checksum_entries_are_rejected: ok
- test_missing_manifest_entry_is_rejected: ok
- test_valid_fixture_is_not_install_or_release_evidence: ok
- test_wrong_commit_with_matching_checksums_is_rejected: ok

All APK inspection calls were mocked in bundle tests. The parser/policy self-test also uses synthetic input. This is actual executed host logic evidence, not cryptographic verification of RC20, not Android installation, not a release authorization. QA workflow at fd012db6be8f5afed805089f6b50b2d553edef07 had no returned run record when queried; host execution supplies independent evidence for these seven cases only. RC20 main candidate CI had passed static audits and JVM gates; strict lint was running. No matrix status changed.
