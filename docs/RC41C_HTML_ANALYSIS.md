# RC41-C offline HTML structure analysis

The source workshop analyzes user-pasted search, directory and chapter HTML independently. Repeated sibling containers, simple tag/class/ID-based selectors, uniquely selected anchor text and distinct same-origin HTTPS links provide candidate search and chapter list rules. Prose candidates use unique container selectors, paragraphs, text length, link density and common content naming hints. Candidate ordering is heuristic; users must explicitly apply each candidate and validate the resulting rules with the existing fixture runner.

Inputs are bounded to 65,536 characters and 4,000 DOM nodes per sample; at most 80 selector candidates are evaluated and eight displayed per stage. Navigation and common non-content nodes are removed during analysis only. This can cause differences from the original parser DOM, so candidate counts are not a guarantee of real extraction. Lists with one item, anchor-only rows, unusual selectors, client-rendered pages and complex layouts may not be detected. No live requests, browser execution, AI model calls or automatic source saving are introduced. The author field and search URL are still user-provided.

Five offline JVM test methods added. Full CI and Android device acceptance are pending. The feature branch inherits RC41-B and earlier unverified changes.
