# RC50-D literal detail rename policy

Implement book-name and author refresh permission from ruleBookInfo.canReName using a shared parser in preflight and the detail reader. Accept literal true/1 and false/0 as strings or JSON primitives; reject unsupported expressions, objects and numeric variants. Explicit false preserves existing nonblank identity while filling missing fields. Absent/null/blank preserves DropSauce's previous automatic detail refresh behavior; this is an intentional compatibility choice rather than a claim of exact Legado semantics. No URL identity changes, no additional requests or script execution are introduced by the permission. Existing request and access-control rules remain in force.

Private 55-record structural projection: all nine existing canReName fields are recognized; nine field-level blockers removed. All nine records still have other known blockers. The known blocked lower bound remains 40 and the not-yet-excluded upper bound remains 15 (13 originally enabled). The production parser has not been run on the complete private input; no live source availability claim.

Regression cases: literal permissions and default, preserve identity/fill missing metadata, blank detail fallback, reject unsupported permissions, retain login and same-origin protections. Full CI pending. No original source data committed.
