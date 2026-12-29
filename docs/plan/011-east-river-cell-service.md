# Item 11: Cell service under the East River on the L

**State:** done. Checked, with no code change.

There's LTE service the whole way on both crossings, with no gaps.

| Direction | Cells |
|---|---|
| Brooklyn bound (`193658`) | 29205636 and 29205628 (PCI 246) from 7:58:36 pm; 29448828 (PCI 372) from 7:59:53 pm |
| Manhattan bound (`003357`) | 29448837 (PCI 373) from 12:45:12 am; 29205629 (PCI 247) from 12:46:09 am |

These are the same sites in other sectors or carriers each way, all TAC 2434.
None is in `station_cells.csv`, so no station is named in mid-river.
1 Av (28855173 and 28855165; PCI 496) and Bedford Av (29256316 and 29256324; PCI 501) aren't either,
and could be tagged.
Item 35 later added cells for stations from all rides.
The only gap was at Bedford Av, 12:43:46 to 12:44:05 am (0:19).
