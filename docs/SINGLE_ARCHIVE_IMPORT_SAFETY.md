# Single archive import safety

Stage CBZ/ZIP/CBR/EPUB/PDF input in a hidden same-filesystem directory, convert CBR in staging, parse with details before publication, and choose a collision-free destination without intentionally replacing existing entries. Reparse at final location to preserve correct IDs/URIs. Clean staging and attempt rollback of a newly published file on exceptions or cancellation.

Scope: single non-TXT archive path only. TXT/generated novel and directory import paths are unchanged. Previous empty placeholder directories are left intact; a suffix is chosen instead. Validation is parser-level and requires chapters; not a complete CRC/decode check of every page or a guarantee of crash durability. No cross-process/external filesystem race guarantee. Cleanup after hard process death and directory reimports require further work.

Eight JVM helper tests plus updated existing source regression. Not yet compiled or run. Android SAF integration and actual CBR/PDF samples remain necessary.
