# Testmap in-process coverage audit

2026-12-12 · scope: the L0 / L1 refs of the 30 edges in `docs/testmap/map.yaml` · base: master 3.2.1 (4eb990e5)

`e2e/verify.py` counts an edge as covered in-process when a ref's `Class.kt` contains the method name.
This audit read every L0 / L1 ref instead and asked whether the test asserts the edge's behaviour.
L2 / L3 refs (device, perf) are out of scope.

Classes:

- **a**: asserts the edge's behaviour (state, semantics or output).
- **b**: renders, writes a witness PNG, greps source text, or asserts only what the test itself set up.
- **c**: the ref is missing or stale.
- **x**: real assertions, but on a different behaviour than this edge (attributed to the wrong edge).

## Summary

| | a | b | c | x | refs |
|---|---|---|---|---|---|
| Before (map at 4eb990e5) | 95 | 14 | 0 | 18 | 127 |
| After (this change) | 116 | 0 | 0 | 0 | 116 |

Counts are per edge × ref (a ref listed on two edges counts twice). All 127 refs resolved to a `fun` of that name (class c = 0). Every L1 in `L1ProductUiTest` asserts state or
semantics before its witness capture; the witness PNG is never the only check.

Edges with no class-a ref for an owner they list (before): `export-system-share` (shared/ui: the L1 asserts
"View in gallery", the desktop substitute; the Share button was bound to a no-op), `editor-font-system-select-export` (no UI test of the pick; the two L0s are
sample loading and a codec round trip), `editor-typeface-style` (bold only; the edge's trigger is the
fill / stroke control), `ios-library-read-upsell` (the L1 dialog is a harness copy of the iOS host's
dialog; the real dialog is only in `iosTest`, which verify does not run), and the `app` / `app/session` /
`desktopApp` owners of most edges (no ref ran in `:app:testDebugUnitTest` or exercised desktop code).

## Per edge, before

`L1` = `L1ProductUiTest` unless named. Evidence is one line on what the test checks.

### pick-to-editor (core)
| Ref | Class | Evidence |
|---|---|---|
| L1 seamFeedShowsEditor | a | Launch pick button → editor composed, preview shown, selected MediaRef is the fed image (picker itself is a seam) |
| L1 editorTabAndTileModeUpdatesConfig | x | Tile mode change; belongs to editor-tile-mode-clamp |
| ProductShellNavTest.mergePickedSelection_replaceVsAppend | a | Replace vs append merge of picked lists |
| ProductShellNavTest.focusAfterPick_fresh_replaces_focus_with_first_new | a | Fresh pick focuses first new item |
| SessionReducerTest.r3_enterEditor_thenNavigateBack_toLaunch | a | EnterEditor → Editor state; back clears selection |
| SessionReducerTest.navigateBack_fromEditor_toLaunch | a | Leaving the editor discards the batch |
| SessionRouteOwnerTest.routeFromLaunchUi_mapsAllSessionStates | a | Session state → shell route mapping |
| WatermarkSessionViewModelTest.enterEditor_requiresNonEmptySelection | a | Empty pick stays on Launch |
| PickerBatchGenerationContractTest.* (6 refs) | b | Tests private helpers defined inside the test file; no product code runs |
| EditorDockStateTest.catalogOrderAndVisibility | x | Tool tab order |
| AdjustToolPanelUiTest.eachSliderWritesTheOldChange_snappedToWholeSteps | x | Adjust sliders |
| TileToolPanelUiTest.gapsWriteWholeNumbersInTheOldRange | x | Tile gaps |

### share-in-to-editor (core)
| Ref | Class | Evidence |
|---|---|---|
| L1 shareInSelectionOpensEditor | b | Harness preloads the selection and route, then asserts the values it set |
| AndroidShareInDirectUriBehaviorTest.enterEditorFromShareUris_… | a | Robolectric MainViewModel: dedup, order, no staging copies, URIs readable |
| AndroidShareInDirectUriTest.productionSources_doNotReferenceShareStagingOrRestoreStore | b | Greps production source text |

### launch-to-about (normal)
| Ref | Class | Evidence |
|---|---|---|
| L1 aboutOverlayRoundTrip | a | About opens over Launch, back returns to Launch |
| ProductShellNavTest.aboutBack_fromLaunch_returnsLaunch | a | Back target |
| ProductShellNavTest.openAbout_remembersReturnRoute | a | Return route kept |
| ProductShellNavTest.overlayBase_about_keepsLaunchOrEditor | a | Base under About |
| ProductShellNavTest.overlayBase_notAbout_isIdentity | a | Base outside About |
| ProductShellNavTest.productShellTransitions_aboutKinds | a | Transition kinds to / from About |
| ProductShellNavTest.productVersion_isNotPlatformLabel | x | Version string constant |
| SessionReducerTest.r1_openAboutFromLaunch_thenBack_toLaunch | a | Reducer round trip |
| SessionRouteOwnerTest.aboutReturnUi_normalizesNonLaunchEditor | a | Return-state normalisation |

### editor-to-about (normal)
| Ref | Class | Evidence |
|---|---|---|
| L1 editorAboutOverlayRoundTrip | a | About from the editor top bar, back returns to the editor with Save visible |
| ProductShellNavTest.aboutBack_fromEditor_returnsEditor_notLaunch | a | Back target |
| SessionReducerTest.r2_openAboutFromEditor_thenBack_toEditor_selectionPreserved | a | Selection survives About |

### launch-to-gallery (normal)
| Ref | Class | Evidence |
|---|---|---|
| L1 inAppGalleryPickEntersEditor | a | Real GalleryDialogShell: pick a card, confirm, editor holds that MediaRef |
| SessionReducerTest.galleryLoaded_opensDialog | a | Gallery state opens |
| SessionReducerTest.toggleGalleryItem_updatesCheck | a | Check toggles |
| SessionReducerTest.dismissGallery_selected_commitsAndEntersEditor | a | Confirm enters the editor |
| SessionReducerTest.dismissGallery_cancel_returnsLaunch | a | Cancel returns |
| SessionReducerTest.navigateBack_fromGallery_clearsPicks | a | Back clears picks |
| GalleryDragAutoScrollTest.* (6 refs) | x | Drag auto-scroll speed maths, not the Launch → gallery path |
| EditorLayoutClassTest.galleryMinCell_yieldsFourColumnsOnPhoneWidth | x | Arithmetic on a constant |

### editor-to-template-sheet (normal)
| Ref | Class | Evidence |
|---|---|---|
| L1 templateSaveApplyDelete | a | Add in typing state, one tap on the row writes the text (ADR-0046-D8), delete confirms and empties |
| ContentTextInspectorGroupUiTest.templatesAreInline_anExpandedListCollapsesIntoTheGroup | a | Inspector: list inline, expand collapses into group |
| ContentTextInspectorGroupUiTest.pointer_aRowUsesItsTemplateAtOnce | a | One click on a row uses its template (ADR-0046-D8; was `pointer_aRowAsksInAPopover_thenUses`) |
| SessionReducerTest.templateDialogs_updateUiState | b | Reducer `UiState.GoTemplate`, which no screen reads any more |
| TemplateEditorTest.isDaoNull_true_when_dao_absent | x | Null-DAO flag only |
| TemplateEditorTest.isDaoNull_false_when_dao_present | x | Null-DAO flag only |

### editor-to-text-edit-sheet (normal)
| Ref | Class | Evidence |
|---|---|---|
| L1 textEditSheetUpdatesWatermark | a | Typing state Done writes the repo text |

### editor-to-custom-color-sheet (edge)
| Ref | Class | Evidence |
|---|---|---|
| L1 customColorSheetUpdatesWatermark | a | Hex commit writes the colour; custom well selected |
| TextColorOptionTest.* (8 refs) | a | Hex parse / format / normalise used by that field |

### editor-to-save-export-sheet (core)
| Ref | Class | Evidence |
|---|---|---|
| L1 exportViaFakePortShowsSuccess | a | Save opens the sheet; Export calls the port; status reads 1 succeeded |
| ExportRecoveryUiTest.u1_showCancel_onlyWhileExporting | a | Cancel only while running |

### editor-to-icon-picker (normal)
| Ref | Class | Evidence |
|---|---|---|
| L1 iconOptionPickUpdatesWatermark | a | Sticker mode, import tile → library + applied icon (system picker is faked) |

### editor-to-add-more-picker (normal)
| Ref | Class | Evidence |
|---|---|---|
| L1 addMoreAppendsSecondImage | a | Add-more appends the second MediaRef |
| ProductShellNavTest.mergePickedSelection_replaceVsAppend | a | Append merge |
| ProductShellNavTest.focusAfterPick_append_keeps_previous_when_still_present | a | Append keeps focus |
| IosLibraryReadUpsellTest.editor_add_more_uses_same_dialog | a | iosTest only; verify does not run it |

### export-save-success (core)
| Ref | Class | Evidence |
|---|---|---|
| L1 exportViaFakePortShowsSuccess | a | Port called once; status 1 succeeded (did not check what the port received) |
| ExportOrchestrationTest.successResult_countsTowardCompleted | b | Sets jobState then counts it |
| ExportRecoveryUiTest.i0_successWhereLine_includesCountAndDestination | a | Success line text |
| TypedExportOutcomeTest.exportedMedia_holdsCompleteSuccessFacts | b | Data-class getters return constructor args |
| DesktopExportPipelinePortTest.exportOne_happyPath_… | a | Real desktop port: unique name, dims, format, pixels match preview |

### export-system-share (normal)
| Ref | Class | Evidence |
|---|---|---|
| L1 exportOpenGalleryAfterSuccess | a | "View in gallery" after success (the desktop share substitute); Share itself was a no-op in the harness |
| ExportShareUriMappingTest.* (4 refs) | a | Android export result → share URI list |

### export-failure-recovery (normal)
| Ref | Class | Evidence |
|---|---|---|
| L1 exportFailureRecovery | a | Injected port failure → Retry failed → second call succeeds; status text both times |
| ExportRecoveryUiTest.u2_…, u3_…, i0_distinctCountsLine…, i0_allFailedSummary…, i0_userFacingFailure… | a | Recovery state, a11y text, no raw exception text |
| ExportOrchestrationTest.failureResult_doesNotCountAsSuccess | b | Sets jobState then counts it |
| TypedExportOutcomeTest.exportFailure_taxonomy_isDistinguishableByType | a | Failure kind → legacy code table (the `assertIs` half is tautological) |
| SaveExportRecoveryContractTest.u2_hostsWireRetryFailed | b | Greps host source text |
| ExportCancellationSessionTest.c4_retryAfterCancel_skipsPriorSuccess_runsRemaining | a | Real session: retry skips prior success |

### android-crash-recovery (edge)
| Ref | Class | Evidence |
|---|---|---|
| L1 recoveryScreenCloseReturns | a | Real RecoveryScreen close fires and Launch shows (the `app` CRASH_COUNT gate is untested) |
| **new** MyAppRecoveryDecisionTest (3 refs, app) | a | The `MyApp` gate itself: below two crashes → normal; two or more of this build → recovery; crashes from an older build → reset once |

### ios-library-read-upsell (edge)
| Ref | Class | Evidence |
|---|---|---|
| L1 libraryReadUpsellContinueSeamsPick | b | The dialog is composed by the harness itself (a copy of IosProductRootHost's) |
| IosLibraryReadUpsellTest.* (9 refs) | a | Real iOS host state machine; iosTest only, not run by verify |

### editor-dual-pane-morph (normal)
| Ref | Class | Evidence |
|---|---|---|
| L1 editorDualPaneMorph | a | 800 dp → inspector tags present, compact absent; 360 dp → phone shell, inspector absent |
| EditorLayoutClassTest.* (7 refs) | a | Breakpoints |
| LargeScreenPresentationTest.dual_pane_uses_large_dialog | a | Large dialog gate |
| ContentTextInspectorGroupUiTest.theFieldWritesTheTextOnEveryChange_andFollowsTheHost | x | Inspector text field |
| ContentStickerInspectorGroupUiTest.theWholeLibrarySitsInTheContentGroup_… | x | Sticker grid layout |

### editor-tile-mode-clamp (normal)
| Ref | Class | Evidence |
|---|---|---|
| L1 editorTabAndTileModeUpdatesConfig | a | Tile tool Single → repo tileMode CLAMP, segment selected |

### editor-typeface-style (normal)
| Ref | Class | Evidence |
|---|---|---|
| L1 editorTypefaceBoldUpdatesConfig | a | Bold weight → repo typeface Bold (fill / stroke not exercised) |

### editor-filmstrip-switch (normal)
| Ref | Class | Evidence |
|---|---|---|
| L1 editorFilmstripSwitchChangesFocus | a | Second thumb → focus moves to it |

### about-in-app-gallery (edge)
| Ref | Class | Evidence |
|---|---|---|
| L1 aboutInAppGalleryToggle | a | Switch fires the preference callback (app persistence untested) |

### export-format-jpeg-png (normal)
| Ref | Class | Evidence |
|---|---|---|
| L1 exportFormatJpegPngSwitchesPrefs | a | PNG / JPEG segments write the prefs (export with the format not checked) |

### about-to-open-source (edge)
| Ref | Class | Evidence |
|---|---|---|
| L1 aboutOpenSourceRoundTrip | a | Opens, back closes, About remains |

### about-wallpaper (edge)
| Ref | Class | Evidence |
|---|---|---|
| L1 aboutWallpaperToggle | a | Switch fires the callback (cmonet preference untested) |

### about-bounds (edge)
| Ref | Class | Evidence |
|---|---|---|
| L1 aboutBoundsToggle | a | Switch fires the callback |

### editor-clamp-drag (normal)
| Ref | Class | Evidence |
|---|---|---|
| L1 editorClampDragUpdatesOffset | a | CLAMP drag on the preview commits a new offset |

### export-cancel (normal)
| Ref | Class | Evidence |
|---|---|---|
| L1 exportCancelStopsHeldJob | a | Cancel replaces Export while running, close locked, Cancel stops the job |
| ExportRecoveryUiTest.u1_showCancel_onlyWhileExporting | a | Cancel visibility |
| ExportCancellationSessionTest.c1_cancelBeforeFirstItem_… | a | Real session cancel: zero success, not saving |

### editor-font-system-select-export (core)
| Ref | Class | Evidence |
|---|---|---|
| FontPanelSessionImportTest.onOpen_loads_distinct_sample_families | x | Sample families load on open; no selection |
| WatermarkFontCodecTest.round_trip_default_system_imported | x | Codec round trip |

### editor-style-then-export (core)
| Ref | Class | Evidence |
|---|---|---|
| L1 editorStyleThenExport | a | Text, size, opacity, colour via real controls, then export succeeds with that config |

### editor-preview-gestures (core)
| Ref | Class | Evidence |
|---|---|---|
| PreviewGestureUiTest.doubleTapWatermarkOpensEditor_butBlankDoubleTapDoesNot | a | Double tap on the mark opens text edit; blank does not |
| PreviewGestureUiTest.secondFingerDoesNotRetargetWatermark_… | a | Pinch commits one size / rotation change |

## After this change

`map.yaml` now lists only class-a L0 / L1 refs. Removed: every b and x ref above (they still run as tests;
they are just no longer counted for these edges). Added:

| Edge | Ref added | What it asserts |
|---|---|---|
| pick-to-editor | AndroidShareInDirectUriBehaviorTest.systemPicker_replacesOnFresh_… (app) | Android picker result replaces / appends / keeps focus |
| pick-to-editor | DesktopImportExportSemanticsTest.commitImport_updatesSessionSelection_… (desktop) | Desktop open fills the real session, exports nothing |
| share-in-to-editor | SessionReducerTest.r3_enterEditor_thenNavigateBack_toLaunch | The shared EnterEditor the share-in path ends in |
| launch-to-gallery | AndroidShareInDirectUriBehaviorTest.selectGallery_freshReplacesThenAppend… (app) | Gallery pick replaces, then appends |
| editor-to-template-sheet | TemplateRoundtripTest.add_list_delete_roundtrip (desktop) | Real Room store add / list / delete |
| editor-to-icon-picker | AndroidIconSelectionCoordinatorTest.success_commitsNewRef_… (app) | Android keeps and commits the picked image |
| editor-to-add-more-picker | AndroidShareInDirectUriBehaviorTest.selectGallery_appendRetains… (app); DesktopImportExportSemanticsTest.commitImport_append_… (desktop) | Append without duplicates, focus kept |
| export-save-success | DesktopImportExportSemanticsTest.exportAndAwait_preservesOrder_… (desktop); C2ExportPortCommonRasterTest.exportOne_textClamp_… (app) | Real session batch export; real Android port writes a decodable PNG |
| export-system-share | **new** L1 exportShareAfterSuccess | No Share before export; after success Share is the commit slot, fires once, no re-export |
| editor-typeface-style | **new** L1 editorPaintStyleStrokeUpdatesConfig; FontToolPanelUiTest.fillStrokeAndWeightsWriteTheOldChanges | Fill / stroke writes the repo paint style |
| about-in-app-gallery | **new** AboutPreferencesAppTest.preferInAppGallery_… (app) | MainViewModel stores the switch in the user DataStore |
| about-wallpaper | **new** AboutPreferencesAppTest.followWallpaper_… (app) | AboutViewModel stores it in cmonet; off never applies the accent; a new launch reads it |
| export-format-jpeg-png | **new** L1 exportWritesTheChosenFormat | The saver is asked for the format picked in the sheet |
| android-crash-recovery | **new** MyAppRecoveryDecisionTest.belowTwoCrashes_…, atTheThreshold_…, crashesRecordedByAnOlderBuild_… (app) | The `MyApp.onCreate` gate, through the extracted `MyApp.recoveryDecision` (one behaviour-preserving product edit) |
| editor-font-system-select-export | **new** L1 editorFontSystemSelectThenExport; FontToolPanelUiTest.pickingAFontAppliesAndKeepsTheListOpen; FontCommitSnapshotTest.applyConfigIf_… (desktop); DesktopImportExportSemanticsTest.saveAs_selectedSystemFont_… (desktop); AndroidExportIntermediateReleaseTest.exportOne_missingSelectedFont_… (app) | Font tool → product FontPanelSession → repo fontRef → export config; selected font changes exported pixels; Android never falls back to the default font |

Strengthened in place: `L1ProductUiTest.exportViaFakePortShowsSuccess` now also checks that the saver received
the focused photo, the editor's watermark and the sheet's prefs.

The L1 harness gained what these need: the export port records what it received, Share counts its clicks,
and the editor gets the product `FontPanelSession` over a two-font fake `WatermarkFontAccess`.

### Owners still without an in-process test verify can run

Under verify's owner rule (`app`, `app/session` need `:app:testDebugUnitTest`; `desktopApp` needs
`:shared:desktopTest`; `iosApp` has no in-process task):

| Edge | Owner | Why |
|---|---|---|
| pick-to-editor, editor-to-icon-picker, editor-to-add-more-picker, export-save-success, export-system-share, editor-font-system-select-export, editor-preview-gestures | iosApp | iOS host code is tested only in `iosTest` / XCUITest; verify runs neither. Needs a device journey or verify running `:shared:iosSimulatorArm64Test`. |
| ios-library-read-upsell | iosApp, shared/ui | The dialog and its state machine live in `IosProductRootHost` (iosMain). `IosLibraryReadUpsellTest` asserts it but only in iosTest. The removed L1 composed its own copy of the dialog. Was counted covered before this audit. |
| editor-preview-gestures | app | The Android preview host is exercised only on a device (L2). The shared gesture layer is covered by `PreviewGestureUiTest`. |
