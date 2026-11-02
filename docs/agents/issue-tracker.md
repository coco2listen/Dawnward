# Issue tracker: GitHub

Issues and specs live in GitHub Issues for `coco2listen/Dawnward`.
Use the `gh` CLI from this repo.

## Conventions

- Verify the target before the first issue write:
  `gh repo view --json nameWithOwner`.
  The expected repository is `coco2listen/Dawnward`.
- Create an issue:
  `gh issue create --title "..." --body-file <path>`.
  Use a UTF-8 file for multiline bodies.
- Read an issue:
  `gh issue view <number> --json number,title,body,labels,comments`.
- List issues:
  `gh issue list --state open --json number,title,body,labels`.
  Add label and state filters as needed.
- Comment:
  `gh issue comment <number> --body-file <path>`.
- Apply or remove labels:
  `gh issue edit <number> --add-label "..." --remove-label "..."`.
  Read `triage-labels.md` for the configured vocabulary.
- Close an issue: post the explanation with `gh issue comment`,
  then run `gh issue close <number>`.
  Post comments separately even if the issue is already closed.
- Link a child issue:
  `gh issue edit <parent> --add-sub-issue <child>`.
  If sub-issues are unavailable, add `Part of #<parent>` to the
  child body and link it from the parent.
- Record blockers using native GitHub issue dependencies:
  `gh issue edit <child> --add-blocked-by <blocker>`.
  If dependencies are unavailable, add
  `Blocked by: #<number>, #<number>` near the top of the body.
  An issue is unblocked when every blocker is closed.

## Pull requests as a triage surface

**PRs as a request surface: no.**

## Skill operations

When a skill says "publish to the issue tracker", create a GitHub issue.
When it says "fetch the relevant ticket", read the referenced issue.

## Wayfinding operations

- Map: one issue labelled `wayfinder:map`, containing Notes,
  Decisions-so-far, and Fog.
- Child ticket: one sub-issue per question, labelled
  `wayfinder:<type>`, where type is research, prototype,
  grilling, or task. Use the parent-link fallback above if needed.
- Blocking: use the dependency conventions above.
- Frontier: inspect the map's open children, exclude assigned
  issues and issues with open blockers, and select the first
  remaining child in map order.
- Claim: assign the ticket before starting work:
  `gh issue edit <number> --add-assignee @me`.
- Resolve: comment with the answer, close the child, then append
  a brief finding and a link to the map's Decisions-so-far.
