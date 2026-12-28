/*
 * Copyright 2026 Morphe.
 * https://github.com/MorpheApp/morphe-patches
 *
 * See the included NOTICE file for GPLv3 Section 7 terms that apply to this code.
 */

package app.morphe.patches.reddit.layout.texttospeech

import app.morphe.patcher.extensions.InstructionExtensions.addInstruction
import app.morphe.patcher.extensions.InstructionExtensions.addInstructions
import app.morphe.patcher.extensions.InstructionExtensions.getInstruction
import app.morphe.patcher.extensions.InstructionExtensions.instructions
import app.morphe.patcher.patch.mutableClassDefBy
import app.morphe.patcher.patch.patch
import app.morphe.patcher.patch.resourceXml
import app.morphe.patcher.util.addInstructionsAtControlFlowLabel
import app.morphe.patcher.util.addMethod
import app.morphe.patcher.util.addPatchInterface
import app.morphe.patcher.util.getReference
import app.morphe.patcher.util.proxy.mutableTypes.MutableClass
import app.morphe.patcher.util.proxy.mutableTypes.MutableMethod
import app.morphe.patcher.util.registersUsed
import app.morphe.patcher.util.smali.ExternalLabel
import app.morphe.patches.reddit.layout.collapseall.ActionBarCommentButtonGroupFingerprint
import app.morphe.patches.reddit.layout.collapseall.CommentTreeApplyOperationFingerprint
import app.morphe.patches.reddit.layout.collapseall.IconConstructorFingerprint
import app.morphe.patches.reddit.layout.collapseall.IconToStringFingerprint
import app.morphe.patches.reddit.layout.autoscroll.MainActivityOnResumeFingerprint
import app.morphe.patches.reddit.layout.collapseall.collapseAllCommentsPatch
import app.morphe.patches.reddit.layout.quickbuttons.PostDetailLinkFingerprint
import app.morphe.patches.reddit.layout.volumekeys.AppCompatActivityDispatchKeyEventFingerprint
import app.morphe.patches.reddit.layout.quickbuttons.PostDetailViewModelStateFingerprint
import app.morphe.patches.reddit.misc.compose.ModifierCompanionFingerprint
import app.morphe.patches.reddit.misc.compose.OffsetFingerprint
import app.morphe.patches.reddit.misc.compose.composePatch
import app.morphe.patches.reddit.misc.settings.settingsPatch
import app.morphe.patches.reddit.misc.version.is_2026_40_0_or_greater
import app.morphe.patches.reddit.misc.version.versionCheckPatch
import app.morphe.patches.reddit.shared.Constants.COMPATIBILITY_REDDIT
import app.morphe.util.indexOfFirstInstructionReversedOrThrow
import app.morphe.util.setExtensionIsPatchIncluded
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import java.util.logging.Logger

private const val EXTENSION_CLASS =
    "Lapp/morphe/extension/reddit/patches/TextToSpeechPatch;"
private const val POST_PAGE_INTERFACE =
    $$"Lapp/morphe/extension/reddit/patches/TextToSpeechPatch$PostPage;"
private const val SCROLL_REQUESTER_INTERFACE =
    $$"Lapp/morphe/extension/reddit/patches/TextToSpeechPatch$ScrollRequester;"
private const val COMMENT_TREE_INTERFACE =
    $$"Lapp/morphe/extension/reddit/patches/CollapseAllCommentsPatch$CommentTree;"
private const val TEXT_CONTENT_INTERFACE =
    $$"Lapp/morphe/extension/reddit/patches/TextToSpeechPatch$TextContent;"

/**
 * Compose group keys of the added icons. Any fixed values work.
 */
private const val POST_ICON_GROUP_KEY = 0x0b1c0058
private const val POST_ICON_SLOT_GROUP_KEY = 0x0b1c0059
private const val COMMENT_ICON_GROUP_KEY = 0x0b1c0057

private const val COMMENT_ICON_OUTER_PADDING_END = 24f
private const val COMMENT_ICON_PADDING_START = 6f
private const val COMMENT_ICON_PADDING_TOP = 10f
private const val COMMENT_ICON_PADDING_END = 6f
private const val COMMENT_ICON_PADDING_BOTTOM = 10f
private const val COMMENT_ICON_SIZE = 12f

private const val POST_ICON_PADDING_START = 20f
private const val POST_ICON_PADDING_TOP = 4f
private const val POST_ICON_PADDING_END = 20f
private const val POST_ICON_PADDING_BOTTOM = 4f
private const val POST_ICON_SIZE = 16f

private const val COLUMN_WEIGHT = 1000f

private const val TTS_SERVICE_ACTION = "android.intent.action.TTS_SERVICE"
private const val SPEECH_SERVICE_NAME =
    "app.morphe.extension.reddit.tts.SpeechService"
private val SPEECH_SERVICE_PERMISSIONS = listOf(
    "android.permission.WAKE_LOCK",
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK"
)

private class IconResources(
    val startGroup: MethodReference,
    val endGroup: MethodReference,
    val iconType: String,
    val iconFlagField: FieldReference,
    val iconSizeField: FieldReference,
    val emptyModifier: FieldReference,
    val clickableMethod: MethodReference,
    val sizeHelper: MethodReference,
    val iconField: FieldReference,
    val iconComposable: MethodReference,
    val padding4Helper: MethodReference,
    val colorLocalField: FieldReference,
    val colorLookupMethod: MethodReference,
    val neutralPaletteField: FieldReference,
    val contentWeakGetter: MethodReference,
    val composerType: String
)

@Suppress("unused")
val textToSpeechPatch = patch(
    name = "Text to speech",
    description = "Adds buttons that read posts and comments aloud. This patch works with Reddit 2026.40.0 and newer."
) {
    compatibleWith(COMPATIBILITY_REDDIT)

    dependsOn(
        settingsPatch,
        versionCheckPatch,
        collapseAllCommentsPatch,
        composePatch
    )

    execute {
        if (!is_2026_40_0_or_greater) {
            return@execute Logger.getLogger(this::class.java.name).info(
                "'Text to speech' does not work with Reddit 2026.39.0 and earlier"
            )
        }

        configureManifest()

        hookCommentTree()
        hookPostDetail()
        val iconResources = hookCommentHeader()
        hookPostContent(iconResources)
        hookMainActivityResume()
        hookHeadsetButton()
        hookCommentBox()
        hookScrollRequester()
        hookScrollTargetOffsets()
        hookTextHighlight()
        hookCommentParagraphs()
        hookPostPageDetach()

        setExtensionIsPatchIncluded(EXTENSION_CLASS)
    }
}

private fun configureManifest() {
    resourceXml("AndroidManifest.xml").use { manifest ->
        val queried = manifest.elements("queries").any { queries ->
            queries.children("intent").any { intent ->
                intent.children("action").any { it.attribute("android:name") == TTS_SERVICE_ACTION }
            }
        }

        if (!queried) {
            val queries = manifest.elements("queries").firstOrNull() ?: run {
                val application = manifest.elements("application").first()
                application.parent!!.insertChild(application.index, "queries")
            }
            queries.appendChild("intent") {
                appendChild("action") { setAttribute("android:name", TTS_SERVICE_ACTION) }
            }
        }

        for (permission in SPEECH_SERVICE_PERMISSIONS) {
            if (manifest.elements("uses-permission").none {
                    it.attribute("android:name") == permission
                }
            ) {
                manifest.root.appendChild("uses-permission") {
                    setAttribute("android:name", permission)
                }
            }
        }

        val application = manifest.elements("application").first()
        if (application.elements("service").none {
                it.attribute("android:name") == SPEECH_SERVICE_NAME
            }
        ) {
            application.appendChild("service") {
                setAttribute("android:name", SPEECH_SERVICE_NAME)
                setAttribute("android:exported", "false")
                setAttribute("android:foregroundServiceType", "mediaPlayback")
            }
        }
    }
}

/**
 * Lets the extension find the comment trees of the open posts.
 */
private fun hookCommentTree() {
    CommentTreeApplyOperationFingerprint.clearMatch()
    CommentTreeApplyOperationFingerprint.method.addInstruction(
        0,
        "invoke-static { p0 }, $EXTENSION_CLASS->setCommentTree($COMMENT_TREE_INTERFACE)V"
    )
    CommentTreeApplyOperationFingerprint.clearMatch()
}

/**
 * Lets the extension get the post of each post page.
 */
private fun hookPostDetail() {
    PostDetailLinkFingerprint.clearMatch()
    PostDetailViewModelStateFingerprint.clearMatch()

    val stateProducerField = PostDetailViewModelStateFingerprint.instructionMatches.first().fieldReference
    val linkHelper = PostDetailLinkFingerprint.instructionMatches[1].methodReference
    val viewModelClass = PostDetailViewModelStateFingerprint.classDef
    val constructor = PostDetailViewModelStateFingerprint.method

    viewModelClass.addPatchInterface(
        POST_PAGE_INTERFACE,
        "patch_getTextToSpeechLink",
        """
            iget-object v0, p0, $stateProducerField
            if-eqz v0, :null_state
            invoke-static { v0 }, $linkHelper
            move-result-object v0
            return-object v0
            :null_state
            const/4 v0, 0x0
            return-object v0
        """
    )

    constructor.addInstruction(
        constructor.indexOfFirstInstructionReversedOrThrow(Opcode.RETURN_VOID),
        "invoke-static/range { p0 .. p0 }, $EXTENSION_CLASS->setPostPage($POST_PAGE_INTERFACE)V"
    )

    PostDetailLinkFingerprint.clearMatch()
    PostDetailViewModelStateFingerprint.clearMatch()
}

/**
 * Lets the player bar attach to the main activity when it resumes.
 */
private fun hookMainActivityResume() {
    MainActivityOnResumeFingerprint.clearMatch()
    MainActivityOnResumeFingerprint.method.addInstruction(
        0,
        "invoke-static { p0 }, $EXTENSION_CLASS->onMainActivityResumed(Landroid/app/Activity;)V"
    )
    MainActivityOnResumeFingerprint.clearMatch()
}

/**
 * Lets the headset button play and pause reading.
 */
private fun hookHeadsetButton() {
    AppCompatActivityDispatchKeyEventFingerprint.clearMatch()
    AppCompatActivityDispatchKeyEventFingerprint.method.addInstructions(
        0,
        """
            invoke-static { p0, p1 }, $EXTENSION_CLASS->dispatchKeyEvent(Landroid/app/Activity;Landroid/view/KeyEvent;)Z
            move-result v0
            if-eqz v0, :dispatch_tts
            return v0
            :dispatch_tts
            nop
        """
    )
    AppCompatActivityDispatchKeyEventFingerprint.clearMatch()
}

/**
 * Hides the comment composer box while reading is playing or paused.
 */
private fun hookCommentBox() {
    CommentComposerBoxFingerprint.clearMatch()
    val drawCallIndex = CommentComposerBoxFingerprint.instructionMatches[1].index
    val method = CommentComposerBoxFingerprint.method
    method.addInstructionsAtControlFlowLabel(
        drawCallIndex,
        """
            invoke-static { }, $EXTENSION_CLASS->hideCommentBox()Z
            move-result t0
            if-nez t0, :skip
        """,
        ExternalLabel("skip", method.getInstruction(drawCallIndex + 1))
    )
    CommentComposerBoxFingerprint.clearMatch()

    CommentComposerDockFingerprint.method.apply {
        // The last interface call draws the box. The code before it keeps the comment draft.
        val drawIndex = indexOfFirstInstructionReversedOrThrow(Opcode.INVOKE_INTERFACE)
        addInstructionsAtControlFlowLabel(
            drawIndex,
            """
                invoke-static { }, $EXTENSION_CLASS->hideCommentBox()Z
                move-result t0
                if-nez t0, :skip
            """,
            ExternalLabel("skip", getInstruction(drawIndex + 1))
        )
    }
}

/**
 * Lets the extension request scrolling of the comment tree being read.
 */
private fun hookScrollRequester() {
    ScrollToCommentIdRequestFingerprint.clearMatch()
    val commentMatches = ScrollToCommentIdRequestFingerprint.instructionMatches
    val commentMethod = ScrollToCommentIdRequestFingerprint.method
    val commentClass = ScrollToCommentIdRequestFingerprint.classDef
    val commentRequestType = (commentMatches.first().instruction as ReferenceInstruction)
        .getReference<TypeReference>()!!.type

    ScrollToTopRequestFingerprint.clearMatch()
    val topMatches = ScrollToTopRequestFingerprint.instructionMatches
    val topMethod = ScrollToTopRequestFingerprint.method
    val topRequestType = (topMatches.first().instruction as ReferenceInstruction)
        .getReference<TypeReference>()!!.type

    ScrollRequesterConstructorFingerprint.clearMatch()
    val constructor = ScrollRequesterConstructorFingerprint.method

    val commentNewInstanceIndex = commentMatches.first().index
    val commentInstructions = commentMethod.instructions
    val cancel = (commentInstructions.take(commentNewInstanceIndex)
        .first { it.opcode == Opcode.INVOKE_VIRTUAL } as ReferenceInstruction)
        .getReference<MethodReference>()!!
    val contextField = (commentInstructions.take(commentNewInstanceIndex)
        .first { it.opcode == Opcode.IGET_OBJECT } as ReferenceInstruction)
        .getReference<FieldReference>()!!
    val commentRequestConstructor = (commentInstructions.drop(commentNewInstanceIndex)
        .first { it.opcode == Opcode.INVOKE_DIRECT_RANGE } as ReferenceInstruction)
        .getReference<MethodReference>()!!
    val launcher = (commentInstructions.drop(commentNewInstanceIndex)
        .first { it.opcode == Opcode.INVOKE_STATIC } as ReferenceInstruction)
        .getReference<MethodReference>()!!
    val jobField = (commentInstructions.drop(commentNewInstanceIndex)
        .first { it.opcode == Opcode.IPUT_OBJECT } as ReferenceInstruction)
        .getReference<FieldReference>()!!

    val topNewInstanceIndex = topMatches.first().index
    val topRequestConstructor = (topMethod.instructions.drop(topNewInstanceIndex)
        .first { it.opcode == Opcode.INVOKE_DIRECT } as ReferenceInstruction)
        .getReference<MethodReference>()!!

    val treeField = (constructor.instructions
        .first { it.opcode == Opcode.IPUT_OBJECT } as ReferenceInstruction)
        .getReference<FieldReference>()!!

    commentClass.addPatchInterface(
        SCROLL_REQUESTER_INTERFACE,
        "patch_scrollToComment",
        """
            invoke-virtual { p0 }, $cancel
            iget-object v0, p0, $contextField
            new-instance v1, $commentRequestType
            const/4 v4, 0x0
            const/4 v5, 0x0
            const/4 v6, 0x0
            const/4 v7, 0x0
            move-object v2, p0
            move-object v3, p1
            invoke-direct/range { v1 .. v7 }, $commentRequestConstructor
            const/4 v2, 0x3
            const/4 v3, 0x0
            invoke-static { v0, v3, v3, v1, v2 }, $launcher
            move-result-object v0
            iput-object v0, p0, $jobField
            return-void
        """
    )

    commentClass.addPatchInterface(
        SCROLL_REQUESTER_INTERFACE,
        "patch_scrollToTop",
        """
            invoke-virtual { p0 }, $cancel
            iget-object v0, p0, $contextField
            new-instance v1, $topRequestType
            const/4 v2, 0x0
            const/4 v3, 0x0
            invoke-direct { v1, p0, v2, v3 }, $topRequestConstructor
            const/4 v2, 0x3
            const/4 v3, 0x0
            invoke-static { v0, v3, v3, v1, v2 }, $launcher
            move-result-object v0
            iput-object v0, p0, $jobField
            return-void
        """
    )

    constructor.addInstructions(
        constructor.indexOfFirstInstructionReversedOrThrow(Opcode.RETURN_VOID),
        """
            iget-object p2, p0, $treeField
            invoke-static { p0, p2 }, $EXTENSION_CLASS->setScrollRequester(${SCROLL_REQUESTER_INTERFACE}Ljava/lang/Object;)V
        """
    )

    ScrollToCommentIdRequestFingerprint.clearMatch()
    ScrollToTopRequestFingerprint.clearMatch()
    ScrollRequesterConstructorFingerprint.clearMatch()
}

/**
 * Uses a negative offset only for comment jumps requested by the reader.
 */
private fun hookScrollTargetOffsets() {
    ScrollTargetViewModelStateFingerprint.clearMatch()
    val stateMethod = ScrollTargetViewModelStateFingerprint.method
    val stateInstructions = stateMethod.instructions
    val stateNewInstances = stateInstructions.mapIndexedNotNull { index, instruction ->
        if (instruction.opcode != Opcode.NEW_INSTANCE) return@mapIndexedNotNull null
        val type = (instruction as ReferenceInstruction).getReference<TypeReference>()!!.type
        index to type
    }
    val targetType = stateNewInstances.groupingBy { it.second }.eachCount()
        .entries.single { it.value == 3 }.key
    val targetNewInstanceIndex = stateNewInstances.filter { it.second == targetType }[1].first
    val targetConstructorIndex = (targetNewInstanceIndex + 1 until stateInstructions.size).first { index ->
        val instruction = stateInstructions[index]
        instruction.opcode == Opcode.INVOKE_DIRECT &&
            (instruction as ReferenceInstruction).getReference<MethodReference>()?.let { method ->
                method.definingClass == targetType && method.name == "<init>"
            } == true
    }
    stateMethod.addInstruction(
        targetConstructorIndex + 1,
        "invoke-static { v0, p1 }, $EXTENSION_CLASS->markScrollTarget(Ljava/lang/Object;Z)V"
    )
    ScrollTargetViewModelStateFingerprint.clearMatch()

    ScrollTargetElementInvokeSuspendFingerprint.clearMatch()
    val offsetMatches = ScrollTargetElementInvokeSuspendFingerprint.instructionMatches
    val scrollStateType = offsetMatches[5].getFieldAccessed().definingClass
    val offsetRegister = offsetMatches[6].instruction.registersUsed[0]
    ScrollTargetElementInvokeSuspendFingerprint.method.addInstructions(
        offsetMatches[6].index + 1,
        """
            invoke-static { v$offsetRegister, p1 }, $EXTENSION_CLASS->getScrollOffset(ILjava/lang/Object;)I
            move-result v$offsetRegister
        """
    )
    ScrollTargetElementInvokeSuspendFingerprint.clearMatch()

    val stateInvokeFingerprint = ScrollTargetStateInvokeFingerprint(scrollStateType)
    stateInvokeFingerprint.clearMatch()
    val invokeMatches = stateInvokeFingerprint.instructionMatches
    val invokeMethod = stateInvokeFingerprint.method
    val invokeInstructions = invokeMethod.instructions
    val stateNewInstanceIndex = invokeMatches[1].index
    val viewStateConstructorIndex = (stateNewInstanceIndex + 1 until invokeInstructions.size).first { index ->
        val instruction = invokeInstructions[index]
        instruction.opcode == Opcode.INVOKE_DIRECT &&
            (instruction as ReferenceInstruction).getReference<MethodReference>()?.let { method ->
                method.definingClass == scrollStateType && method.name == "<init>"
            } == true
    }
    val targetReadIndex = (stateNewInstanceIndex + 1 until viewStateConstructorIndex).first { index ->
        invokeInstructions[index].opcode == Opcode.CHECK_CAST
    }
    val targetRegister = invokeInstructions[targetReadIndex].registersUsed[0]
    val stateRegister = invokeInstructions[viewStateConstructorIndex].registersUsed[0]
    invokeMethod.addInstruction(
        viewStateConstructorIndex + 1,
        "invoke-static { v$stateRegister }, $EXTENSION_CLASS->onScrollViewStateCreated(Ljava/lang/Object;)V"
    )
    invokeMethod.addInstruction(
        targetReadIndex + 1,
        "invoke-static { v$targetRegister }, $EXTENSION_CLASS->onScrollTargetRead(Ljava/lang/Object;)V"
    )
    stateInvokeFingerprint.clearMatch()
}

/**
 * Adds the text to speech icon to the header of comments.
 */
private fun hookCommentHeader(): IconResources {
    CommentHeaderFingerprint.clearMatch()
    val headerMatches = CommentHeaderFingerprint.instructionMatches
    val headerMethod = CommentHeaderFingerprint.method
    val headerClass = CommentHeaderFingerprint.classDef

    HeaderStateToStringFingerprint.clearMatch()
    val stateMatches = HeaderStateToStringFingerprint.instructionMatches
    val idField = stateMatches[1].getFieldAccessed()
    val collapsedField = stateMatches[3].getFieldAccessed()

    ActionBarCommentButtonGroupFingerprint.clearMatch()
    val groupMatches = ActionBarCommentButtonGroupFingerprint.instructionMatches
    val startGroup = groupMatches[2].getMethodCalled()
    val endGroup = groupMatches[4].getMethodCalled()

    IconToStringFingerprint.clearMatch()
    IconConstructorFingerprint.clearMatch()
    ModifierCompanionFingerprint.clearMatch()
    OffsetFingerprint.clearMatch()

    val paddingHelper = headerMatches[10].getMethodCalled()
    val padding4Fingerprint = Padding4HelperFingerprint(paddingHelper.definingClass)
    padding4Fingerprint.clearMatch()
    val padding4Helper = padding4Fingerprint.method

    CommentHeaderColorsFingerprint.clearMatch()
    val colorMatches = CommentHeaderColorsFingerprint.instructionMatches
    val colorLocalField = colorMatches[1].getFieldAccessed()
    val colorLookupMethod = colorMatches[2].getMethodCalled()
    val neutralPaletteField = colorMatches[3].getFieldAccessed()

    NeutralContentWeakGetterFingerprint.clearMatch()
    val contentWeakGetter = NeutralContentWeakGetterFingerprint.instructionMatches[1].getMethodCalled()

    val modifierType = headerMethod.parameterTypes[0].toString()
    val stateType = headerMethod.parameterTypes[2].toString()
    val composerType = headerMethod.parameterTypes[5].toString()

    val resources = IconResources(
        startGroup = startGroup,
        endGroup = endGroup,
        iconType = IconToStringFingerprint.classDef.type,
        iconFlagField = IconConstructorFingerprint.instructionMatches[0].getFieldAccessed(),
        iconSizeField = IconConstructorFingerprint.instructionMatches[1].getFieldAccessed(),
        emptyModifier = ModifierCompanionFingerprint.instructionMatches.first().getFieldAccessed(),
        clickableMethod = headerMatches[4].getMethodCalled(),
        sizeHelper = headerMatches[6].getMethodCalled(),
        iconField = headerMatches[8].getFieldAccessed(),
        iconComposable = headerMatches[9].getMethodCalled(),
        padding4Helper = padding4Helper,
        colorLocalField = colorLocalField,
        colorLookupMethod = colorLookupMethod,
        neutralPaletteField = neutralPaletteField,
        contentWeakGetter = contentWeakGetter,
        composerType = composerType
    )
    val thenMethod = OffsetFingerprint.instructionMatches[1].methodReference
    val weightConstructor = headerMatches[11].getMethodCalled()

    val applyLayoutWeightMethod = headerClass.addMethod(
        name = "patch_applyLayoutWeight",
        accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
        returnType = modifierType,
        parameters = listOf(stateType, modifierType),
        smali = """
            move-object/from16 v0, p0
            iget-object v1, v0, $idField
            iget-boolean v2, v0, $collapsedField
            invoke-static { v1, v2 }, $EXTENSION_CLASS->showCommentIcon(Ljava/lang/String;Z)Z
            move-result v1
            if-eqz v1, :no_weight
            new-instance v1, ${weightConstructor.definingClass}
            const v2, ${COLUMN_WEIGHT.toRawBits()}
            const/4 v3, 0x1
            invoke-direct { v1, v2, v3 }, $weightConstructor
            move-object/from16 v0, p1
            invoke-interface { v0, v1 }, $thenMethod
            move-result-object v0
            return-object v0
            :no_weight
            move-object/from16 v0, p1
            return-object v0
        """
    )

    val drawIconMethod = addTextToSpeechIconMethod(
        ownerClass = headerClass,
        methodName = "patch_drawCommentTextToSpeechIcon",
        groupKey = COMMENT_ICON_GROUP_KEY,
        stateType = stateType,
        composerType = composerType,
        clickIdSmali = "iget-object v8, v0, $idField",
        outerPaddingEnd = COMMENT_ICON_OUTER_PADDING_END,
        paddingStart = COMMENT_ICON_PADDING_START,
        paddingTop = COMMENT_ICON_PADDING_TOP,
        paddingEnd = COMMENT_ICON_PADDING_END,
        paddingBottom = COMMENT_ICON_PADDING_BOTTOM,
        iconSize = COMMENT_ICON_SIZE,
        showIconSmali = """
            iget-object v2, v0, $idField
            iget-boolean v3, v0, $collapsedField
            invoke-static { v2, v3 }, $EXTENSION_CLASS->showCommentIcon(Ljava/lang/String;Z)Z
            move-result v2
            if-eqz v2, :end
        """,
        clickMethod = "$EXTENSION_CLASS->getClick(Ljava/lang/String;)Lkotlin/jvm/functions/Function0;",
        resources = resources
    )

    val endReplaceGroupIndex = headerMatches[13].index
    val composerRegister = headerMethod.getInstruction(endReplaceGroupIndex).registersUsed[0]
    headerMethod.addInstructions(
        endReplaceGroupIndex + 1,
        """
            move-object/from16 t0, p2
            move-object/from16 t1, v$composerRegister
            invoke-static/range { t0 .. t1 }, $drawIconMethod
        """
    )

    val materializeIndex = headerMatches[2].index
    val modifierRegister = headerMethod.getInstruction(materializeIndex).registersUsed[1]
    headerMethod.addInstructions(
        materializeIndex,
        """
            move-object/from16 t0, p2
            move-object/from16 t1, v$modifierRegister
            invoke-static/range { t0 .. t1 }, $applyLayoutWeightMethod
            move-result-object v$modifierRegister
        """
    )

    padding4Fingerprint.clearMatch()
    CommentHeaderColorsFingerprint.clearMatch()
    NeutralContentWeakGetterFingerprint.clearMatch()

    return resources
}

/**
 * Adds the text to speech icon to its own row above the post text, and remembers the
 * post id of each post content so the icon of a post can be clicked.
 */
private fun hookPostContent(resources: IconResources) {
    PostUnitViewStateToStringFingerprint.clearMatch()
    val stateMatches = PostUnitViewStateToStringFingerprint.instructionMatches
    val metadataField = stateMatches[1].getFieldAccessed()
    val contentField = stateMatches[3].getFieldAccessed()

    PostMetadataToStringFingerprint.clearMatch()
    val postIdField = PostMetadataToStringFingerprint.instructionMatches[2].getFieldAccessed()

    PostUnitViewStateConstructorFingerprint.clearMatch()
    val constructor = PostUnitViewStateConstructorFingerprint.method
    constructor.addInstructions(
        constructor.indexOfFirstInstructionReversedOrThrow(Opcode.RETURN_VOID),
        """
            iget-object t0, p0, $metadataField
            if-eqz t0, :no_saved_post_id
            iget-object t1, t0, $postIdField
            goto :saved_post_id
            :no_saved_post_id
            const/4 t1, 0x0
            :saved_post_id
            iget-object t0, p0, $contentField
            invoke-static { t0, t1 }, $EXTENSION_CLASS->rememberPostContent(Ljava/lang/Object;Ljava/lang/String;)V
        """
    )

    PostContentFingerprint.clearMatch()
    val contentMatches = PostContentFingerprint.instructionMatches
    val contentClass = PostContentFingerprint.classDef
    val composerType = resources.composerType
    val contentType = contentField.type

    val drawIconMethod = addTextToSpeechIconMethod(
        ownerClass = contentClass,
        methodName = "patch_drawPostTextToSpeechIcon",
        groupKey = POST_ICON_GROUP_KEY,
        stateType = contentType,
        composerType = composerType,
        clickIdSmali = "move-object v8, v0",
        outerPaddingEnd = null,
        paddingStart = POST_ICON_PADDING_START,
        paddingTop = POST_ICON_PADDING_TOP,
        paddingEnd = POST_ICON_PADDING_END,
        paddingBottom = POST_ICON_PADDING_BOTTOM,
        iconSize = POST_ICON_SIZE,
        showIconSmali = """
            invoke-static { v0 }, $EXTENSION_CLASS->showPostIcon(Ljava/lang/Object;)Z
            move-result v2
            if-eqz v2, :end
        """,
        clickMethod = "$EXTENSION_CLASS->getPostClick(Ljava/lang/Object;)Lkotlin/jvm/functions/Function0;",
        resources = resources
    )

    val checkMethod = contentMatches[4].getMethodCalled()
    val slotHelperMethod = contentClass.addMethod(
        name = "patch_drawPostTextToSpeechIconBeforeSlot",
        accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
        returnType = "V",
        parameters = listOf(contentType, "Z", composerType),
        smali = """
            move-object/from16 v0, p0
            move-object/from16 v1, p2
            move-object v2, v1
            check-cast v2, ${resources.startGroup.definingClass}
            const v3, $POST_ICON_SLOT_GROUP_KEY
            invoke-virtual { v2, v3 }, ${resources.startGroup}
            invoke-static { v0, p1 }, $checkMethod
            move-result v3
            if-nez v3, :end
            invoke-static { v0, v1 }, $drawIconMethod
            :end
            const/4 v3, 0x0
            invoke-virtual { v2, v3 }, ${resources.endGroup}
            return-void
        """
    )

    val ifEqzIndex = contentMatches[5].index
    val slotInvokeIndex = contentMatches[1].index
    val composerRegister = contentMatches[1].instruction.registersUsed[2]
    val contentRegister = contentMatches[2].instruction.registersUsed[0]
    val stateRegister = contentMatches[2].instruction.registersUsed[1]
    val layoutContentField = contentMatches[2].getFieldAccessed()
    val flagField = contentMatches[3].getFieldAccessed()

    PostContentFingerprint.method.addInstructions(
        ifEqzIndex + 1,
        """
            move-object/from16 t0, v$contentRegister
            move-object/from16 t1, v$composerRegister
            invoke-static/range { t0 .. t1 }, $drawIconMethod
        """
    )
    PostContentFingerprint.method.addInstructions(
        slotInvokeIndex,
        """
            move-object/from16 t0, v$stateRegister
            iget-object t1, t0, $layoutContentField
            iget-boolean t2, t0, $flagField
            move-object/from16 t3, v$composerRegister
            invoke-static { t1, t2, t3 }, $slotHelperMethod
        """
    )

    PostUnitViewStateToStringFingerprint.clearMatch()
    PostMetadataToStringFingerprint.clearMatch()
    PostUnitViewStateConstructorFingerprint.clearMatch()
    PostContentFingerprint.clearMatch()
}

/**
 * Adds a method that draws the text to speech icon if [showIconSmali] enables it,
 * and calls [clickMethod] with the value set by [clickIdSmali] when the icon is clicked.
 */
private fun addTextToSpeechIconMethod(
    ownerClass: MutableClass,
    methodName: String,
    groupKey: Int,
    stateType: String,
    composerType: String,
    clickIdSmali: String,
    outerPaddingEnd: Float?,
    paddingStart: Float,
    paddingTop: Float,
    paddingEnd: Float,
    paddingBottom: Float,
    iconSize: Float,
    showIconSmali: String,
    clickMethod: String,
    resources: IconResources
): MutableMethod {
    val outerPaddingSmali = if (outerPaddingEnd == null) {
        // Same column as the comment icons.
        """
            invoke-static { }, $EXTENSION_CLASS->getPostIconStart()F
            move-result v5
            const/4 v6, 0x0
            const/4 v7, 0x0
            const/4 v8, 0x0
            invoke-static/range { v4 .. v8 }, ${resources.padding4Helper}
            move-result-object v4
        """
    } else {
        """
            const/4 v5, 0x0
            const/4 v6, 0x0
            const v7, ${outerPaddingEnd.toRawBits()}
            const/4 v8, 0x0
            invoke-static/range { v4 .. v8 }, ${resources.padding4Helper}
            move-result-object v4
        """
    }

    return ownerClass.addMethod(
        name = methodName,
        accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
        returnType = "V",
        parameters = listOf(stateType, composerType),
        smali = """
            move-object/from16 v0, p0
            move-object/from16 v1, p1
            check-cast v1, ${resources.startGroup.definingClass}
            const v2, $groupKey
            invoke-virtual { v1, v2 }, ${resources.startGroup}
            $showIconSmali

            sget-object v2, ${resources.iconField}
            iget-wide v3, v2, ${resources.iconSizeField}
            iget-boolean v6, v2, ${resources.iconFlagField}
            invoke-static { }, $EXTENSION_CLASS->getPostIcon()I
            move-result v5
            new-instance v2, ${resources.iconType}
            invoke-direct { v2, v3, v4, v5, v6 }, ${resources.iconType}-><init>(JIZ)V

            sget-object v4, ${resources.emptyModifier}
            $outerPaddingSmali
            const/4 v5, 0x1
            const/4 v6, 0x0
            const/4 v7, 0x0
            $clickIdSmali
            invoke-static { v8 }, $clickMethod
            move-result-object v8
            const/16 v9, 0xe
            invoke-static/range { v4 .. v9 }, ${resources.clickableMethod}
            move-result-object v4

            const v5, ${paddingStart.toRawBits()}
            const v6, ${paddingTop.toRawBits()}
            const v7, ${paddingEnd.toRawBits()}
            const v8, ${paddingBottom.toRawBits()}
            invoke-static/range { v4 .. v8 }, ${resources.padding4Helper}
            move-result-object v4

            const v5, ${iconSize.toRawBits()}
            invoke-static { v4, v5 }, ${resources.sizeHelper}
            move-result-object v4

            invoke-static { }, $EXTENSION_CLASS->getPostDescription()Ljava/lang/String;
            move-result-object v3

            sget-object v7, ${resources.colorLocalField}
            invoke-virtual { v1, v7 }, ${resources.colorLookupMethod}
            move-result-object v7
            check-cast v7, ${resources.neutralPaletteField.definingClass}
            iget-object v7, v7, ${resources.neutralPaletteField}
            invoke-virtual { v7 }, ${resources.contentWeakGetter}
            move-result-wide v5
            const/4 v7, 0x0
            move-object v8, v1
            const/4 v9, 0x0
            const/16 v10, 0x10
            invoke-static/range { v2 .. v10 }, ${resources.iconComposable}

            :end
            const/4 v2, 0x0
            invoke-virtual { v1, v2 }, ${resources.endGroup}
            return-void
        """
    )
}

/**
 * Highlights the sentence being read in text paragraphs.
 */
private fun hookTextHighlight() {
    TextContentDrawFingerprint.clearMatch()
    val drawMethod = TextContentDrawFingerprint.method
    val lastStringIndex = TextContentDrawFingerprint.instructionMatches.last().index
    val instructions = drawMethod.instructions

    val textContentType = drawMethod.parameterTypes[0].toString()
    val textContentClass = mutableClassDefBy(textContentType)
    val rawTextField = textContentClass.fields.first { it.type == "Ljava/lang/String;" }
    val rawTextFieldRef =
        "${textContentClass.type}->${rawTextField.name}:${rawTextField.type}"
    textContentClass.addPatchInterface(
        TEXT_CONTENT_INTERFACE,
        "patch_getRawText",
        """
            iget-object v0, p0, $rawTextFieldRef
            return-object v0
        """
    )

    val pCallIndex = instructions.indices.firstOrNull { index ->
        if (index <= lastStringIndex) return@firstOrNull false
        val instruction = instructions[index]
        if (instruction.opcode != Opcode.INVOKE_VIRTUAL) return@firstOrNull false
        val methodRef = (instruction as? ReferenceInstruction)?.getReference<MethodReference>()
            ?: return@firstOrNull false
        methodRef.parameterTypes.isEmpty() && methodRef.returnType.startsWith("L") &&
            instructions.getOrNull(index + 1)?.opcode == Opcode.MOVE_RESULT_OBJECT
    } ?: error("TextContent builder toAnnotatedString call not found")

    val pCall = instructions[pCallIndex] as ReferenceInstruction
    val pCallMethod = pCall.getReference<MethodReference>()!!
    val builderType = pCallMethod.definingClass
    val builderRegister = pCall.registersUsed[0]

    val spanStyleConstructor = instructions.mapNotNull { instruction ->
        if (instruction.opcode != Opcode.INVOKE_DIRECT_RANGE) return@mapNotNull null
        val methodRef = (instruction as ReferenceInstruction).getReference<MethodReference>()!!
        val parameters = methodRef.parameterTypes.map { it.toString() }
        if (methodRef.name == "<init>" && methodRef.returnType == "V" &&
            parameters.size == 15 &&
            parameters[0] == "J" && parameters[1] == "J" &&
            parameters[6] == "Ljava/lang/String;" &&
            parameters[7] == "J" &&
            parameters[11] == "J" &&
            parameters[14] == "I"
        ) methodRef else null
    }.first()

    val spanStyleType = spanStyleConstructor.definingClass

    val addStyleMethod = instructions.mapNotNull { instruction ->
        if (instruction.opcode != Opcode.INVOKE_VIRTUAL) return@mapNotNull null
        val methodRef = (instruction as ReferenceInstruction).getReference<MethodReference>()!!
        if (methodRef.definingClass == builderType && methodRef.returnType == "V" &&
            methodRef.parameterTypes.map { it.toString() } == listOf(spanStyleType, "I", "I")
        ) methodRef else null
    }.first()

    val helperName = "patch_drawTextHighlight"
    mutableClassDefBy(drawMethod.definingClass).addMethod(
        name = helperName,
        accessFlags = listOf(AccessFlags.PRIVATE, AccessFlags.STATIC),
        returnType = "V",
        parameters = listOf(builderType, textContentType),
        smali = """
            invoke-interface { p1 }, $TEXT_CONTENT_INTERFACE->patch_getRawText()Ljava/lang/String;
            move-result-object t20
            invoke-static { p1, t20 }, $EXTENSION_CLASS->getHighlight(Ljava/lang/Object;Ljava/lang/String;)J
            move-result-wide t21
            const-wide/16 t23, -0x1
            cmp-long t25, t21, t23
            if-eqz t25, :done
            const/4 t26, 0x20
            shr-long t27, t21, t26
            long-to-int t29, t27
            long-to-int t30, t21
            new-instance t0, $spanStyleType
            const-wide/16 t1, 0x0
            const-wide/16 t3, 0x0
            const/4 t5, 0x0
            const/4 t6, 0x0
            const/4 t7, 0x0
            const/4 t8, 0x0
            const/4 t9, 0x0
            const-wide/16 t10, 0x0
            const/4 t12, 0x0
            const/4 t13, 0x0
            const/4 t14, 0x0
            const-wide t15, 0x8078909c00000000L
            const/4 t17, 0x0
            const/4 t18, 0x0
            const/16 t19, 0xf7ff
            invoke-direct/range { t0 .. t19 }, $spanStyleConstructor
            invoke-virtual { p0, t0, t29, t30 }, $addStyleMethod
            :done
            return-void
        """
    )

    drawMethod.addInstructionsAtControlFlowLabel(
        pCallIndex,
        "invoke-static { v$builderRegister, v1 }, ${drawMethod.definingClass}->$helperName($builderType$textContentType)V"
    )

    TextContentDrawFingerprint.clearMatch()
}

/**
 * Remembers the rich text elements of each comment body.
 */
private fun hookCommentParagraphs() {
    CommentBodyStateToStringFingerprint.clearMatch()
    val bodyStateType = CommentBodyStateToStringFingerprint.classDef.type
    CommentBodyMapperFingerprint.clearMatch()
    val mapperMethod = CommentBodyMapperFingerprint.method
    val instructions = mapperMethod.instructions

    val returnIndex = instructions.indexOfLast { it.opcode == Opcode.RETURN_OBJECT }
    val constructorIndex = (returnIndex - 1 downTo 0).first { index ->
        val instruction = instructions[index]
        if (instruction.opcode != Opcode.INVOKE_DIRECT_RANGE) return@first false
        val methodRef = (instruction as? ReferenceInstruction)?.getReference<MethodReference>()
        methodRef != null && methodRef.definingClass == bodyStateType && methodRef.name == "<init>"
    }
    val constructor = instructions[constructorIndex] as ReferenceInstruction
    val richTextRegister = constructor.registersUsed[4]

    mapperMethod.addInstructions(
        returnIndex,
        """
            move-object/from16 v0, p1
            invoke-static { v0, v$richTextRegister }, $EXTENSION_CLASS->rememberCommentParagraphs(Lcom/reddit/domain/model/Comment;Ljava/util/List;)V
        """
    )

    CommentBodyStateToStringFingerprint.clearMatch()
    CommentBodyMapperFingerprint.clearMatch()
}

/**
 * Stops reading when the post detail screen being read is detached.
 */
private fun hookPostPageDetach() {
    AdaptivePdpScreenDetachFingerprint.clearMatch()
    val method = AdaptivePdpScreenDetachFingerprint.method
    val screenType = "Lcom/reddit/postdetail/adaptive/AdaptivePdpScreen;"
    val getViewModelMethod = method.instructions.mapNotNull { instruction ->
        if (instruction.opcode != Opcode.INVOKE_VIRTUAL) return@mapNotNull null
        val methodRef = (instruction as? ReferenceInstruction)?.getReference<MethodReference>()
            ?: return@mapNotNull null
        if (methodRef.definingClass == screenType && methodRef.parameterTypes.isEmpty() &&
            methodRef.returnType.startsWith("L")
        ) methodRef else null
    }.first()

    method.addInstructions(
        method.indexOfFirstInstructionReversedOrThrow(Opcode.RETURN_VOID),
        """
            invoke-virtual { p0 }, $getViewModelMethod
            move-result-object t0
            invoke-static { t0, p1 }, $EXTENSION_CLASS->onPostPageDetached(Ljava/lang/Object;Landroid/view/View;)V
        """
    )

    AdaptivePdpScreenDetachFingerprint.clearMatch()
}
