# Kayo artwork-first home and discovery

The application home is a native root destination, separate from the five discovery views. It shows one work with a real continuation, a compact overview of manga, adult manga, anime, Galgame and novels, and actual recent activity. Recommendations appear only when an existing source supplies them. A saved playhead, chapter/page, launch time and measured duration are different kinds of data; never substitute one for another.

## Section behavior

- **Manga and adult manga:** retain the owning source, filters, identity and original detail/reader callbacks. Show a lower cover strip when real eligible art exists. Selecting a cover changes the preview; opening or resuming is an explicit action.
- **Anime:** place the optional selection strip above the work on roomy wide windows. Keep the existing episode selection, playback/session ownership, saved position, and history fallback when direct continuation is unavailable.
- **Galgame:** use the existing discovery and local-library views. A wide window can place the retained shelf under native navigation. A recent launch opens a preview and does not promise to load an external save.
- **Novel:** show a lower selection strip on roomy discovery windows using the currently loaded catalogue only. Existing search, source choice, pagination, and exact saved chapter/block remain authoritative.

Global overview reads each section's existing records without combining their persistent stores, credentials, or source identities. No new background catalogue request is needed to show recommendations. The artwork model keeps original aspect ratios and never borrows an unrelated image as a fallback.

## Interaction and verification

Keep native navigation and back ownership, touch/keyboard selection, press/hover/focus feedback, and reduced-motion / increased-contrast behavior. Separate preview selection and opening; keep selection stable across layout changes and returning from detail. Bound artwork decode and pager heights, and reflow for short windows and large text. The layout can borrow the placement of lower and upper selection strips from Steam Big Art and the [PS5 user experience](https://blog.playstation.com/2020/10/15/first-look-playstation-5s-next-generation-user-experience/) without bundling reference artwork.

Verify from an installed build: use the five real routes, select an item without opening it, open and return with keyboard and pointer, check exact resume positions, and compare narrow, wide, short, large-text, and reduced-motion windows. Playback and enhancement changes retain the existing renderer and controls. A successful build does not establish visual or device acceptance.

### Preserve behavior at the boundaries

- A selection or carousel animation is not permission to open a work. A newer preview request cancels the older motion, and an outgoing section cannot activate its actions.
- Settings search keeps keyboard ownership when moving to an actual control. A remembered homepage target is restored only for keyboard navigation on return, with a live fallback when the target has disappeared.
- Reader layout recalculation does not publish a new checkpoint on its own. Return from search restores the visible location separately from the authoritative resume locator.
- Download selection and deferred removal use the scoped task identity and generation. If the task changes or leaves the chosen filter, ask the user to select it again instead of applying the old confirmation.
- A comments-source panel blocks interaction underneath it without treating a close as a new visit. A real work, provider, or sort change can still reset its own list.
