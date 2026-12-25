# Sync architecture (built in 1.4.0)

## Facts it is built on
- Google Drive stores files. It has no transactions, no locks and no reliable order between two phones, and changes can take a while to show up.
- So **no phone ever changes a file another phone writes**, and the database file itself is never synced.

## Remote layout, in Drive's hidden app folder
```
v1/<vault>/locks/<hash>            master key, locked by recovery password and recovery key
v1/<vault>/file/<id>               one photo or document; the id is a keyed hash of the content, so it is stored once
v1/<vault>/snap/<time>-<phone>     cloud backup: database, settings, list of files; written last
v1/<vault>/sync/<phone>/<number>   one set of changes; names the hash of the one before and what the phone knew
```
Only its own phone writes a device folder, so there is nothing to collide on. A missing or altered batch breaks the hash chain and is noticed.

## Records
- Each version carries a vector that counts every phone's changes. It tells whether one version contains the other or both were changed apart.
- A set of changes is stored in the database before it is sent, together with the versions it announces: a retry sends exactly the same.
- Every row gets a random UUID next to its local number (schema v8). References travel as UUIDs and become local numbers on arrival.
- Database triggers write each insert, change and delete to a local change log in the same transaction, so a change can't be saved without being logged.
- A deletion is a record too (tombstone), kept until every known phone has seen it.
- Batches are applied in one transaction. Applying one twice changes nothing.

## Conflicts
| Kind of record | Two phones changed it apart |
|---|---|
| Payments, refunds, adjustments, retention, allocations, attendance, contract values, rates | **Never decided by the app.** Both versions are kept, the record is marked, and the owner chooses. Until then totals use the version already on this phone and say so |
| New records on both phones | Both kept. The existing duplicate check then flags look-alikes |
| Notes, captions, progress and similar | Different fields are merged; the same field asks the owner |
| Deleted here, changed there | Kept and shown for a decision |

After applying, the finance engine recalculates and the discrepancy checks run again.

## Keys
| Key | Purpose | Where |
|---|---|---|
| Database key, file key | This phone's storage | Wrapped by the Android Keystore; never leave the phone |
| Vault master key | Cloud backups and sync | Random; on the phone wrapped by the Keystore, in Drive wrapped by the recovery password and by the recovery key |
| Recovery password, recovery key | Open the vault on a new phone | With the owner only. **Losing both makes the cloud data unreadable for everyone** |
| PIN, fingerprint | Open the app | Local; no part in any encryption above |

A Google account gives access to the encrypted files, never to their content.

## Changing the recovery password
1. A new random master key, locked by the new password and a new recovery key, is prepared on the phone. The old one stays in use.
2. Everything in `v1/<old>/` is stored again under `v1/<new>/`, encrypted with the new key. File names change too, because they depend on the key.
3. `v1/<old>/moved/<new>` tells the other phones. It holds no secret. The new key is never stored under the old one: that would leave it open to the old password.
4. The phone switches, the locks of the old vault are deleted, then each old file after its counterpart is stored.

Interrupted, it goes on with the next backup or sync. Other phones stop, ask for the new password and then move what they still had put into the old vault. If two phones change it at the
same moment, all settle on the same one of the two. Tested with the connection cut after every single write (`VaultChangeTest`).

**What it can't do:** a backup file or a copy of the cloud folder that somebody already has keeps opening with the password of its time. Google may keep deleted files for a while on its side.
A phone keeps its previous key (wrapped by its Keystore) to fetch late arrivals.

## Removing files nobody needs
Needed is what a record on the phone uses, what was deleted in the last 30 days, and what any kept backup of any phone lists. Anything else is marked (`v1/<vault>/gone/<id>-<time>`) and
deleted seven days later if it is still not needed. A phone that needs a marked file stores it again and takes the mark away. A phone tidies up only when it has received every set of changes
and no decision is open.

## Limits that will remain
Not real time. Android decides when background work runs. A phone that never comes online again keeps its unsent changes.
