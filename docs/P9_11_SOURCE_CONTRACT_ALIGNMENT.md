# P9.11 source contract test alignment

CI run 46346062978 at 19296b7dd4c83931705357d34e05e12066241216: strict Android Lint succeeded; 342 unit tests ran, 1 failed (NovelExtensionCompatibilityTest.kt:57). The failing assertion checked the pre-refactor literal using the implicit lambda parameter it. The shared readClearance(url) helper now performs this operation on Dispatchers.IO. Preserve the original silent-probe assertion and check the new lookup, thread boundary, and lifecycle/rejected-cookie guard. These are source-contract checks, not behavioral device tests.

The five revised string assertions were checked against the exact committed Activity source. No production code or lint configuration changed in this follow-up. Full CI and real-device validation remain required.
