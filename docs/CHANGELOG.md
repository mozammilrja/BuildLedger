# Changelog

## 2.1.8 (15), signed and public 28/12/2026
Same key, installs over every version from 2.0.0 on and keeps the data. Database version 13, unchanged. Material is seen everywhere now, with what it cost:
- **Home:** the total says how much of it is labour and mistri, contractors, material and other expenses. Below, the materials with quantity, price and cost, the most expensive first, and at each work what its material cost. Until now only labour stood there.
- **All materials:** the cost of all of them, what is paid and what isn't, and one line each with quantity, price, the work it was for and rupees. Until now the list only said how much was left in the store, which is 0 for everything bought for a work. A search or a filter adds up what it finds.
- **Materials & stock:** the cost at the top, and only what is really in the store below it.
- **Construction work:** the cost of material on every card. A plumbing work says "Plumbing" there and no longer "Electrical", the name of its group.
- **Report "Material consumption":** what was bought, for which work, at what price; what is paid. It had no amounts at all.

## 2.1.7 (14), signed and public 28/12/2026
Same key, installs over every version from 2.0.0 on and keeps the data. Database version 13, unchanged. For work that somebody does for one agreed price:
- **A contractor needs no phone number.** It can be added later. Until now the form didn't let anybody through without one.
- **A new contractor is added where the work is begun:** "Add a contractor…" at the end of the list, and back in the form they are chosen already.
- **The page of the work says who does it:** the name with the agreed price, what is left to pay or "Paid", and a tap leads to their page. Before, it said "Nobody yet" and asked for somebody with a daily wage. If nobody is named, it asks.
- **The agreed amount is as old as the first payment for it.** Whoever enters a work months later saw every payment as one made ahead, because the price was dated on the day it was typed in.
- **Smart import knows contractors by name,** as it does workers. A day of attendance never means a contractor.

## 2.1.6 (13), signed 28/12/2026, not published
Same key, installs over every version from 2.0.0 on and keeps the data. Database version 13, unchanged. What was missing when the owner's own bills and lists were entered:
- **A material can get another name.** On its page, the pencil at the top: name, unit and category. Bills, stock and costs stay with it and show the new name at once; what it was called before is in the history. A name that another material has already is refused.
- **A tile from the tile list keeps its boxes when it is renamed.** Its material follows now. Until now the stock of a renamed tile stood at 0, and what had been bought for it was no longer found from the tile.
- **Two equal payments to the same person are asked about once.** Whoever chose "Save anyway" found the same question again under "items to audit". The answer is kept there now, and it can be decided again. If two older ones nobody was asked about are equal too, that question stays.
- **Smart import: "Import anyway".** A payment with the same amount as another one within three days is left out, because it is usually the same one twice. If it is a second one, one tap takes it too. The same for payments and expenses from a CSV file.
- **Without a project** the purchase form said "This material already exists". It says "Create a project first" now.
- **Correcting a payment to a smaller amount asks nothing any more.** On an overpaid work BuildLedger stopped and offered to record the excess as an advance, although the correction made the overpayment smaller.
- **A decision about an overpayment ends with it.** Once the payments are right, a later overpayment of the same work is asked about again, whatever was decided about the old one.
- **Ledger:** a tap on "Verified credit" leads to what was decided, where it can be decided again.

## 2.1.5 (12), signed 28/12/2026, not published
Same key, installs over every version from 2.0.0 on and keeps the data. Database version 13, unchanged. What the tests on the owner's phone brought to light:
- **The warning "Unverified overpayment" goes away with each of the three decisions,** Verify, Resolve and Dismiss. Until now only Verify did it, and after the other two there was no way left; whoever pressed one of them is rid of the warning after the update. The page now says what to do, leads to
  the payment that may be wrong, and lets you decide again. If more is paid too much later than you decided about, BuildLedger asks again; before, it stayed silent. A supplier who was paid ahead is explained there too.
- **A message is on the screen at once,** in the place of the one before. Until now it waited until the earlier one had had its four seconds, or as long as Android's "Time to take action" is set to: whoever corrected a mistake went on reading about it. On all pages.
- **Payment PDF: "All workers (0)"** stood above the right summary when the page was opened for a kind of work nobody had worked for yet. The number is right now; the amounts and the PDF always were.
- **Calculators: Share answers at once,** also while a message is on the screen. It waited for the message to go.

## 2.1.4 (11), signed and public 27/12/2026
Same key, installs over every version from 2.0.0 on and keeps the data. Database version 13, unchanged.
- **The app is called "BuildLedger" on the phone,** no longer "BuildLedger 2" (owner, 27/12/2026). Whoever still has a 1.x version beside it tells them apart by the icon: the new one is a B laid from bricks with one in red, the old one a grid of thin lines.

## 2.1.3 (10), signed and public 27/12/2026
The first public version after 1.2.0. Same key, installs over every version from 2.0.0 on and keeps the data. Database version 13, unchanged.
- **The clock and the battery can be read after turning the phone,** in the light theme. In 2.1.2 they turned white on white, because the black start page came first; in earlier versions the same happened after changing the design.
- **On an opened foldable and on 10-inch tablets** the full names on Home, "Attendance" and "Calculator", were divided at the end, and "Net difference" was cut off. They are whole now.
- **A gap between two amounts** in four more places, which touched on small phones with large text and with Android's largest text: the cards in "Construction work", the figures of a worker and of a contractor, and those of a floor and a room.

## 2.1.2 (9), signed 27/12/2026, not published
Same key, installs over 2.0.0, 2.0.1, 2.1.0 and 2.1.1 and keeps the data. Database version 13, unchanged.
- **A splash screen of its own.** The icon is there at once, the name comes up below it, and the red brick glows until the records are open; then it fades into the finished Home page. Until now the icon was followed by an empty page with a spinner.
- **Pages show their shape while they load:** grey bars where names and amounts will stand, with a soft light passing over them, on more than 100 pages. No zeros that jump to the real amount, no "nothing here yet" for a blink. Where nothing comes, the page says so; without a project, reports
  waited for ever.
- **A PIN of four digits,** or six, or eight, as you choose. The lock shows as many dots and opens with the last digit; "Unlock" isn't needed any more. "Change PIN" is new; until now the lock had to be switched off for that. A PIN set earlier keeps working.
- **The keys of the lock react to every touch.** A finger that moved a little while pressing, as fingers do, had no effect; in every version since 1.0.0. On small phones and on a phone on its side the lower keys lay outside the screen; now all twelve are always there.
- **Names in full:** "Calculator" and "Attendance" on Home instead of "Calc" and "Attend", "Net difference", "Balance", "Account".
- **The page of a project that was deleted** in the meantime could close the app. It says now that the entry isn't there any more.

## 2.1.1 (8), signed 27/12/2026, not published
Same key, installs over 2.0.0, 2.0.1 and 2.1.0 and keeps the data. Database version 13: one new column, for the name of a worker's trade.
- **A payment PDF for each worker by name, for one type of worker, for one kind of work such as tiles, or for all:** days worked with the wage rate of each day, every payment with its date and method, and what remained after it. For all dates, the last 7 days, a month or any dates; a period
  begins with what remained before. Download puts it into the phone's Downloads in one step, Share hands it to WhatsApp or any other app; also as a picture or an Excel table. From "Wages to pay", from every worker, from the page of each kind of work and from the reports. The
  receipt of a wage payment now says what remained after it.
- **Workers aren't limited to labour and mistri any more.** More than 40 kinds to choose from, first those who do the work it is for: tile mistri, tile helper and marble mistri for tiles, plumber and plumber helper for plumbing, and so on. Whoever isn't
  among them gets any name you type, and whether their wages count as labour or as a trade. Every list, filter, report and work page shows these names, with their own line of days, rate and cost. A misspelt name is corrected for everybody at once.
- **Your own kinds of work, such as painting or putty,** start with a name and one tap, from "By category" and from the form for a new work. Their names can be changed, and they can be removed while nothing is in them.
- **Who works here:** the page of each kind of work lists its people with days, rate and what is still to pay, and adds new ones on the spot. The wage rate also stands in "Wages to pay" and next to each kind of worker.
- **Every kind of work has a page of its own:** tiles, plaster, electrical and all others, under Work → "By category" and in Simple Mode. It shows what labour, mistri, material and other costs came to, how far the work is, and what is still
  to pay. From 10 % on it estimates what labour and mistri will still cost, and so the final cost and the price per sq ft. A new work starts with one tap; attendance, material, payments and other costs are entered from the same page.
- **All the tiles in the house, floor and walls:** what is laid in each room, what is planned, and which rooms aren't in the list yet. One tap sets the work to what is laid.
- **Bought for a work:** a purchase can be counted for the work it is for, together with recording the bill, with its day and number. It costs once, on the supplier's account, and the work keeps the price of its own bill. Attendance opened for
  a work ticks the people who work on it.
- **A purchase can be corrected or taken back.** Until now a wrong quantity or price stayed for ever, and every purchase got the day it was typed in. Each purchase and order has a page now, opened from the work, the supplier, the orders, the
  stock log or the search. Supplier, stock, work and totals follow at once; what it was before stays in the history.
- **A bill can have several materials,** each for its own work: "Another material on this bill". Transport and tax on it have a field.
- **Paid at the counter:** "Paid already" records the payment to the supplier together with the purchase, so nothing is shown as owed.
- **An order with several materials, as an accepted offer makes it, could never be delivered.** Now every material has its own quantity on delivery, also when only a part comes.
- **Material left over goes back into the store** and no longer counts for the work.
- **Walls in the tile list were as large as the floor.** A wall is now all four walls of the room × the tiled height, and skirting the way round it. Entries saved earlier stay as they are; open them to correct them.
- **"Who got this money?"** The versions before 2.0.0 recorded wages with a typed name at best, never with the worker. After moving the records, everybody's remaining amount would be too high. Now each worker, the attendance list,
  the pay page and "Wages to pay" say what isn't counted yet, and one page puts it right: one tap for each payment, or one for all where it is clear, by the name on it or because only one person worked there. It can be taken back, every step stays in the history, and no total changes.
- **The payment form** counts a payment for the worker whose name is typed, if nobody else can be meant. It says so before saving, and it can be switched off.
- Two equal payments are no possible duplicate any more once it is said that two people got them. A finding that is gone is resolved by itself, also when others remain, and comes back if it is there again.
- **The records are there much faster after starting.** The database works out its key from 256,000 rounds of a formula, and did that anew for each of its connections. BuildLedger now does it once and keeps the result, protected by the phone's Keystore.
- **Runs from Android 10 on;** until now it needed Android 12. Everything works there but voice entry, for which Android has a recogniser that works without the internet only since version 12; the microphone of the keyboard works as before.
- **On Android 12 and 12L, restoring a backup (since 1.0.0) and photos and papers (since 1.1.0) failed** on phones without newer system updates, because of functions that came with Android 13; so did the three staircase calculators and roots in own formulas. The whole test suite now also runs on Android 10, 11 and 12, and every Java call of the finished app is looked up in Android's list.
- **A photo taken in the evening** by a camera that doesn't note its time zone was filed 5½ hours late, sometimes under the next day. Now its own time counts. Only new photos are affected.
- **English on every phone.** On a phone set to another language, names of months and weekdays appeared in that language, digits could change, and in Urdu or Arabic the whole app ran from right to left.
- **Messages no longer hide behind the window they belong to.** "Recovery exceeds the open advance" or "Choose both photos" appeared at the lower edge of the screen, underneath the open window, so Save seemed to do nothing.
- **The back gesture moves the page with the finger,** from the left and from the right edge: the page before lies underneath, a little darker, with its menu, and comes into place; letting go early brings the page back. Until now both pages were
  faded into each other. Opening a page is the same movement the other way round, and the tabs change softly. Quick add, the project list and the filter windows come up from below, can be pulled down, and give way to the back gesture. With "Less
  movement" switched on, or animations off in Android, nothing moves.
- **It fits every device.** All pages are now checked on 17 kinds of displays, from the smallest phones to foldables, tablets and large windows, upright and sideways, and with the largest text Android offers. On small phones and with large text, words,
  amounts and dates are no longer divided or cut off: the text gets a little smaller, takes a second line, or fewer things stand in a row. On its side a phone keeps room for the list, on a tablet lines stay short enough to read, and the keyboard no
  longer covers fields in lists. Unfolding a phone or connecting a keyboard doesn't start the page anew.
- **Text in proportion on small phones.** Letters had the same size on every phone, so on a small one headings, amounts and buttons took much of the screen. They now get smaller with it, small text only a little, so that it stays easy to read. Phones of the
  usual size and larger ones look as before, and Android's text size still makes everything larger.
- **"Text size" in "Simple Mode and display" now counts in windows too,** such as sheets, questions, the calendar and the lock. Until now only the pages got larger. Together with Android's own
  text size it at most doubles the text; every page is checked up to there.
- **A gap between names and amounts.** Where a long name or large text filled the line, the amount next to it touched it ("₹3,54,805Budget:"). Some 90 kinds of lines keep a gap now, and the check of all pages looks for it.
- **Windows that are taller than the screen can be scrolled,** for example a form in landscape or with large text, whose Save button couldn't be reached, and the licence texts in About.
- **Two taps that did nothing:** a delivered bill in "Purchase orders" now opens, and adding a check to a list is greyed out until something is written.
- **If the records can't be opened** (a storage fault, or the phone lost its key), the app no longer closes again and again. It says that nothing was deleted, and offers to try again or to restore a backup.

## 2.1.0 (7), signed 26/12/2026, not published
Same key, installs over 2.0.0 and 2.0.1 and keeps the data. Database version 12, unchanged.
- **Every labourer and mistri has an account of their own:** each day worked and each payment with its date, and what remained to be paid after it. Money paid ahead is shown apart and never lowers what is owed for other work or to others.
- **Pay one person:** the remaining amount is filled in; amount, day, method and a note can be changed, and it says before saving what will remain. What is more than that becomes an advance. BuildLedger asks when the same amount was
  just recorded for the same person, and when the work account as a whole is overpaid by it.
- **Wages to pay:** everybody with days, wages, payments and what remains, whoever gets most first. From the attendance list, the workers, the ledger, the payment form and Simple Mode.
- **In the daily attendance** you see next to each name what remains, with a Pay button.
- Money paid for a work without saying to whom is pointed out before anybody is paid twice.
- The same wage paid to two people within a week is no longer reported as a possible duplicate; the same person twice still is.
- **The active tab has one colour,** icon and word, on Home and on all other tabs, light and dark. In the light theme the choices "Full", "Half" and "Absent" have an outline.

## 2.0.1 (6), signed 26/12/2026, not published
It corrects what the checks on a real phone (Nothing Phone (2a), Android 17) and a test that presses every button of every screen found in 2.0.0. Same key, installs over
2.0.0 and keeps the data. Database version 12, unchanged.
- **The Home button leads home again.** After opening something from Home (Attend, "View all", Projects), pressing Home did nothing, and even by way of another tab it brought back the screen that had just been
  left. In every version since 1.0.0.
- **Forms keep what you typed when Android closes the app in the background,** for example while you look something up in another app: payments, advances, settlements, expenses, contracts, attendance, workers, contractors,
  projects, buildings, floors, rooms, work accounts, and the windows that open on top of a screen. Until now some came back empty, and in others the dates silently became today or a choice was gone. Filters and the month in
  the attendance calendar are kept too. Passwords and PINs are never kept.
- **Everything is stored once.** A double tap on Save could not double payments, expenses, purchases and stock before; now neither extra work, money held back, milestones, loans, tiles, people and all other records. If Android
  closes the app at the very moment a payment was stored, the form says so when you come back, instead of showing its entries as if they weren't saved.
- **"Fix by" of a snag and "Expected delivery" of an order** showed today although no date was set, and none was saved. They are empty until you choose one.
- **Screen readers say which option is chosen:** filters, payment method, attendance, lists, export format, pricing, theme, day in the calendar, and what is ticked off. Until now only the colour or a sign showed it. Days in
  calendars are read as dates ("26/12/2026, full day").
- **Voice entry listens in the English your phone has.** It asked for Indian English only and gave up when just British or American English was installed.
- About says correctly that photos and documents are encrypted by BuildLedger itself (they are, since 1.1.0). Prices are per "bag", not per "bags". A little more room between text and switches.

## 2.0.0 (5)
Contains everything planned for 1.5.0 to 1.9.0. Database version 12.
- **New signing key, new package `com.buildledger.home`, new name "BuildLedger 2".** The password of the first key is lost. 2.0.0 installs beside 1.x; records move once by backup (`DATA_MIGRATION.md`).
- **Restore check:** after every restore, records, sums and files of the backup are compared with the app.
- **Tablets and landscape:** menu at the side, two columns or several cards in a row where there is room; turning the phone keeps what is open and typed.
- **Voice entry**, optional, in text fields, with Android's on-device recognition only; asks for the microphone at the first tap and says so when a phone can't do it offline.
- **One accepted offer is one account or order**, also when two phones accept it before they sync. A second accepted offer for the same work is pointed out.
- **Sync:** a reference to a record that hasn't arrived yet waits for it instead of being lost; all phones learn when two records were found to be one; a change that clashes with another record stays a question
  until it is answered. All found with random histories of three phones.
- An entry deleted on another phone shows "Not here any more" instead of an empty screen; payment rows in the audit are tall enough to tap.
- **Construction journey:** 25 stages from planning to handover, which can be renamed, moved, skipped and added to; what waits for what; dates planned from it; milestones, material lists, diary per stage.
- **Budget and forecast:** budget with reserve, by stage and by kind of work; warnings from 80 %. Work accounts, purchases and expenses belong to one stage at most, so the parts always add up to the total.
- **Money and loans:** savings, family, bank loans, money received, instalments with interest and principal, extra payments, charges, repayment plan, cash flow month by month, EMI calculator. Loan
  payments never count as cost of the building.
- **Quotations:** offers of contractors and suppliers with discount, transport and tax, compared item by item; accepting one makes one work account or one order, never two.
- **Estimate (BOQ) and rooms:** planned against real quantities; doors, windows, points, fittings, furniture; quantities for the usual finishes from the size of the room; rough house cost.
- **Quality and handover:** 11 inspection checklists, snags with what was done and who checked, incidents, approvals; warranties, maintenance, handover of each work.
- **Own formulas**, nine new reports (all formats), tax read from scanned bills, notices without details, and more in the daily notice (maintenance, warranties, milestones, budgets).
- **Simple Mode** for a house owner: what was paid and what is due, five large actions, four places at the bottom. Payments and purchases are entered one question at a time, with the same checks,
  duplicate and overpayment warnings as the ordinary forms. Advanced Mode is everything as before; both use the same records and totals.
- **Accessibility:** text up to 150 % on top of Android's own size, high contrast (text at least 7:1), less movement. Screen readers no longer meet icon characters; switches, checkboxes, search
  and calculator fields have names; dialogs have a "Close". With large text, amounts shrink a little instead of losing digits. Checked automatically on 271 screens (`AccessibilityTest`).
- **Changing the recovery password now changes the encryption key too.** Everything in the cloud is encrypted anew and the old vault is emptied: the old password and key open nothing there any more.
  Other phones ask for the new password once. The change survives any interruption.
- **Photos and documents nobody needs any more are removed from the cloud**, a week after they were first found unused. Whatever a record, a kept backup, or a deletion of the last 30 days needs stays.

## 1.4.0 (4), not signed
Contains what was planned as 1.3.0 and 1.4.0: both use the same storage layer and database version 9.
- **Two builds from one source.** `offline` has no network permission and no Google code. `google` adds the optional account. Same app id and key, so one can replace the other without losing data.
- **Encrypted cloud backup** (google build): each photo is uploaded once, a backup counts only after it was fetched back and checked, the newest 7 of each phone are kept, any phone can restore with the
  recovery password or key.
- **Sync between phones** (google build): works offline, exchanges encrypted sets of changes. The same record changed on two phones is never overwritten: both versions are shown and the owner decides.
  A deletion never takes records with it that the other phone didn't know about. A bill entered on two phones waits instead of counting twice.
- The check for duplicate payments is fast in long ledgers (20,000 payments: 16 s before, together with sync; now 3 s).
- **Google sign-in itself is not tested yet:** it needs the owner's client id (`GOOGLE_SETUP.md`). Everything behind it was tested against a stand-in server.
- New original app icon: a letter B laid from bricks, the last one red. It replaces the icon from the design export, whose rights weren't cleared.

## 1.2.0 (3), signed 25/12/2026
- **Recovery password and recovery key.** Either one opens your backups on a new phone. The key is shown once, to write down.
- **Automatic encrypted backups** into a folder you choose: daily to weekly, the latest 3 to 30 kept. Each is read back and checked before it counts; you are told when one fails.
- **Backups of any size.** Earlier versions ran out of memory at roughly 130 MB, which a few dozen site photos reach.
- **The app keeps working normally after a backup.** Earlier versions stopped updating open screens and could crash until restarted.
- A double tap or a retry can't record the same payment, expense, purchase or stock entry twice.
- Every record has a permanent identity, a revision and, when deleted, a tombstone: the basis for using several phones (database version 8).
- Backups from 1.0.0 and 1.1.0 can still be restored. **Backups made by 1.2.0 can't be restored into older versions.**

## 1.1.0 (2), signed 25/12/2026
- **Photos, bills and documents are now encrypted by the app**, with their own key. Files saved by 1.0.0 are converted at the first start.
- **A saved photo survives a power cut.** In 1.0.0, losing power within seconds of saving could leave an empty photo.
- Opening or sharing a document no longer needs a plain copy on the phone.
- The licences of all libraries are listed under About. English only, also for library texts.
- Same database version as 1.0.0. Backups from 1.0.0 and older restore into it.

## 1.0.0 (1), 25/12/2026
First production release.
