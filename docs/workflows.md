# Workflows

An unfinished connection belongs to the current draft. Changing workflows, archiving the draft or removing the source step or outcome cancels the connection. Select a source again to start another connection.

Open **More → Workflows**. Each entry shows its draft step count and publication status. Search saved workflows by name using **Search** or the keyboard search action and choose **Load more workflows** for the next page of matching results. Use **Clear search** to reload the list while keeping the selected status filter. Select a saved definition or choose **New workflow**. A new workflow returns its input.

## Navigate and edit a workflow

Open **Full screen** to work on the diagram. The header shows the workflow name, step count and connection count. Use **Hide inspector** for more canvas space and **Show inspector** to edit the selected step. On a narrow screen, swipe along the toolbar to reach additional actions. **Done** returns to the editor with your changes. Choose **Save draft** there to save them.

For a larger canvas, choose **Enter immersive mode** (the expand icon beside **Done**). The graph fills the workspace. Use the floating toolbar to find steps, connect outcomes, arrange the graph or open the inspector. The lower controls zoom, fit the graph between the toolbars and center the selected step or entry.

Tap a step to open the inspector as a bottom sheet. Swipe down or choose **Close inspector** to return to the graph. While connecting an outcome, tapping a step sets the destination. The exit icon or Android Back returns to the regular designer with your current zoom, position, selection and previous inspector visibility.

A mouse wheel zooms around the pointer. Drag with the secondary or middle mouse button to pan. Tap a step to inspect it, long-press and drag to place it, or pinch and pan to navigate. On a tablet the inspector can sit beside the canvas.

Large workflows open at a readable size around the entry or selected step. Use **Fit** to see the whole graph, even when it needs less than 1% zoom, **Entry** to return to the starting step when nothing is selected, and **Focus** to return to a selected step. **Find step** searches names, IDs, kinds and groups. For large graphs, **Choose destination** lets you search for a connection target.

Choose an outcome and destination to connect steps. Choose **Add group** to label related steps and **Edit group** to change membership. Collapsing a group changes its presentation and preserves its executable connections.

In the group editor, search by step name or ID to find members in large workflows. The selected count includes steps outside the current search. Choose **Save group**, then **Save draft** to persist your changes.

The designer displays the full step and connection counts. Search results show outgoing routes and selecting a step centers it at reading size. Opening a hidden member from the outline temporarily reveals it. **Arrange** offers left-to-right and top-to-bottom layouts. New graphs use available portrait space until positions are saved. To wire a branch on the canvas, select its source, choose **Connect** and a named outcome, then tap the destination or find it in the outline. Keyboard arrow keys and TalkBack movement actions reposition editable steps.

The Android instrumentation fixture [Release readiness review](../app/src/androidTest/assets/workflows/release-readiness.json) has 16 steps, 18 connections, two groups and multiple terminal paths. `WorkflowComplexDesignerAcceptanceTest` creates a disposable instance, arranges it for the device, reveals a collapsed group member, edits and restores an outcome, publishes the graph and runs the native blocked-release path. With the optional `workflowLibraryScreenshot` prefix it captures both the full graph and the focused approval step.

Configure typed inputs and outputs under **Schemas and resource bindings**. Name an account or device slot, select its kind and set its resource ID. Reference it in a step as `slot:<name>`. The step inspector can map a literal, workflow input or another step’s output to a value. Use the JSON fields when you need to edit the complete definition.

## Import and export templates

Open **Workflow templates** in the library or editor. Choose **Open JSON file** or **Paste JSON** and then **Preview template**. Review the workflow name and step count. Supply replacement values for your environment and choose **Import as a new draft**. Save any unsaved edits first. If the draft was imported but its details could not load, reopen it from **Saved workflows**. Importing again creates another copy.

To reuse a workflow, open it and choose **Export saved draft** or select a published version and choose **Export published template**. Review the template and use **Save JSON file** to choose a destination. Only the template is saved. Replacement values you enter stay out of the exported file. Check the file before sharing.

## Save, publish and run

Run input belongs to the current workflow. Switching workflows or creating a draft clears it.

**Save draft** preserves your edits. **Validate draft** checks the definition without starting a run. **Publish first version** validates the draft and creates version 1. **Publish new version** publishes later revisions. **Saved workflows** takes you back to the searchable library, where each row shows its publication status. Select a configured runtime profile, enter the run input as JSON and choose **Run published version**. Open an execution to inspect its steps and history, review a pending decision or cancel the execution. A tool approval displays the arguments of the exact operation.

Choose a pinned version under **Published versions** to compare it with the draft, restore it after confirmation, or use it for new runs, bindings and exports. Unknown schema versions and step kinds open for inspection.

**Trigger bindings** associates a published version with a Watcher, schedule, device event, owner-delivered webhook or GitHub pull request event. Pause a binding to suspend new admissions from that source. Retire a binding to end admissions permanently. Returning to the app refreshes the selected workflow’s executions and trigger records while retaining unsaved draft edits. After a connection failure, use **Refresh connection** to reload that history. If GAIA already accepted a start or rerun, the app retains its execution ID and refreshes the same run.

The list initially shows **Active** workflows. Use **Archived** or **All** to search those records by name. Select **Archive workflow** and confirm to retire a definition permanently. Archived workflows retain their graph, execution history, trigger records and published template. Start new executions and edit bindings from an active workflow.

Open **Notifications → Notification preferences → Workflows** to choose in-app or push delivery when the server advertises the category. In-app delivery defaults to enabled and push defaults to disabled. A workflow notification opens the referenced execution and its history. Reopening it refreshes the same run.

## Android emulator acceptance

The instrumented `WorkflowDesignerAcceptanceTest` exercises the full-screen canvas, persisted layout, version comparison and restoration, and binding retirement. It delivers a trigger while the activity is in the background and checks that a label edit preserves typed tool arguments, mapping expressions and unknown metadata. The optional `workflowScreenshot` argument saves the full-screen designer to the test app’s external files.

`WorkflowNotificationAcceptanceTest` posts through the production Android notification renderer, taps the notification in the system shade and opens the execution in the signed-in shell. It covers repeated activation, recovery after a dropped connection and invalid deep links. This fixture posts locally. All three instrumented suites use the disposable native OAuth session.

The instrumented `WorkflowsAcceptanceTest` uses the native screen, repositories, Retrofit client and an authenticated disposable backend. Its `workflowBridge` argument selects the existing native acceptance session bridge on numeric loopback. Reverse the backend and bridge ports to a dedicated test emulator, install the development and Android-test APKs there, and run the test class with the AndroidJUnitRunner. The test creates a decision through the editor, publishes and starts a version, approves the exact prompt and verifies the completed output and history. It then searches for the workflow, checks the archive confirmation, and opens the archived execution and published template through the status filters.

Choose **Choose child workflow** in a subworkflow, a for-each step, or an expanded parallel branch. Search by name and choose a published version. GAIA stores the selected workflow ID and version together. Searches stay in the parent workflow’s project and use the signed-in account. Each branch has its own input mapping and pinned target. The same controls are available when adding a step and when editing it.

The agent inspector offers model, assistant and allowed-tool pickers. Trigger editors can list Watchers, trusted devices and their advertised events, and GitHub installations and repositories available to your account. Existing saved references stay visible when a resource is unavailable.
For the published regional delivery example, run `WorkflowRegionalPerformanceTest` with an authenticated disposable `workflowBridge` and its `workflowRegionalId`. It verifies 256 steps, 255 connections and 128 outputs before exercising Fit, Focus, button zoom, two-finger pinch and panning. The button tests measure both 100% to 80% and 80% to 64% in each direction. The latter crosses the 70% transition between detailed cards and the overview. Both views share the same routed connections. A separate touch-zoom stage taps the on-screen buttons at a fixed cadence and verifies the resulting zoom level. The test writes OS frame timing CSV sections and a percentile summary for each stage under the app’s external files directory in `workflow-design`. Pass `workflowLibraryScreenshot` to also capture Fit, medium zoom and Focus. Each summary breaks down its slowest frame into time before Android begins handling input, time on the UI thread, and time after rendering is queued. Compare these phases with a two-step control on the same device and viewport. Timing depends on device, rendering backend and system load.
For a small-graph comparison, point `workflowRegionalId` at a published two-step workflow and pass `workflowBenchmarkControl=true`. Use the same output ID (`route-127`), label and position, and place the source at the regional graph’s minimum x/y. These constraints keep Fit and Focus, caption height and the swipe viewport comparable. The test records the viewport in pixels next to the traces.

Open a Watcher-triggered execution and tap **Open originating Watcher check** to read the exact check and its evidence, including checks outside recent history. Older per-item executions can open the verified Watcher's history. The Android opt-in `WorkflowWatcherOriginAcceptanceTest` takes `workflowBridge` and `workflowWatcherExecution` for an owner-scoped fixture with a retained check and summary.
