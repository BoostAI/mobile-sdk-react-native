//
//  RNBoostAIChatPanel.swift
//  BoostAI React Native
//
//  The SDK's ChatViewController as used by every chat panel the wrapper creates (embedded
//  `BoostAIChatView`, `openChatModal`, `BoostAIAvatarView`): custom element rendering, URL
//  handling, `startConversationOnLoad` and the `isDialog` header buttons.
//

import Foundation
import UIKit
import BoostAI

final class RNBoostAIChatViewController: ChatViewController, ChatViewControllerDelegate {

    /// Embedded in a React Native view (`BoostAIChatView`) rather than presented by the wrapper.
    let isEmbedded: Bool

    /// Show close and minimize in the header (minimize hidden by `header.hideMinimizeButton`).
    var isDialog: Bool {
        didSet {
            if isViewLoaded && isDialog != oldValue { applyHeaderPolicy() }
        }
    }

    /// Embedded panels only: the header's close/minimize (and the feedback sheet's close in dialog
    /// mode) remove the embedded chat instead of dismissing anything.
    var onEmbeddedClose: (() -> Void)?
    var onEmbeddedMinimize: (() -> Void)?

    /// `chatResponseViewDataSource`, `urlHandlingDelegate` and `delegate` are weak in the SDK.
    private let elementRenderer = RNBoostAIElementRenderer.shared
    private let urlHandler = RNBoostAIUrlHandler.shared
    private lazy var feedbackDelegate = RNBoostAIFeedbackDelegate(panel: self)
    private var filterObserverToken: ObservationToken?
    private var attachObserverToken: ObservationToken?
    private var hasStarted = false
    /// Input stays blocked from load until the panel has a conversation (`startOrResumeConversation`):
    /// a waiting panel, and a released one until it attaches. Like Android's waiting panels.
    private(set) var isInputHeld = false
    /// Set while `attachToConversation` runs the SDK's `startOrResumeConversation`.
    private var isAttaching = false
    /// Presented panels: the SDK's minimize button was tapped, so the dismissal that follows is a
    /// minimize (polling carries on), not a close.
    private var isMinimizing = false

    init(customConfig: ChatConfig?, isEmbedded: Bool, isDialog: Bool, startConversationOnLoad: Bool) {
        self.isEmbedded = isEmbedded
        self.isDialog = isDialog
        super.init(backend: ChatBackend.shared, customConfig: customConfig)
        self.startConversationOnLoad = startConversationOnLoad
        RNBoostAIChatPanels.register(self)
        chatResponseViewDataSource = elementRenderer
        urlHandlingDelegate = urlHandler
        delegate = self
    }

    required init?(coder: NSCoder) {
        fatalError("init(coder:) is not supported")
    }

    deinit {
        filterObserverToken?.cancel()
        attachObserverToken?.cancel()
    }

    /// Many SDK paths branch on `presentingViewController` ("we are in a modal"): close/minimize
    /// buttons, delete conversation (dismisses), the feedback sheet's close, the swipe-dismiss
    /// observer. For a child view controller UIKit answers with the presenter of the nearest
    /// presented *ancestor*, so an embedded chat inside an RN `<Modal>` or a modally presented
    /// screen would dismiss (or hijack the presentation delegate of) the host screen. An embedded
    /// panel is never presented itself.
    override var presentingViewController: UIViewController? {
        return isEmbedded ? nil : super.presentingViewController
    }

    override func viewDidLoad() {
        super.viewDidLoad()  // calls start() when `startConversationOnLoad`
        if !hasStarted {
            RNBoostAIChatPanels.addWaiting(self)
            // The SDK's `isBlocked` defaults to true but its didSet (which makes the text view
            // read-only and disables the submit button) only runs from `startOrResumeConversation`,
            // so a waiting panel would accept typing and Return would send (starting a conversation).
            isInputHeld = true
            isBlocked = true
        }
        // The filter picker rebuilds the header items, then publishes filterValuesChanged
        // (synchronously, on the main queue).
        filterObserverToken = BoostUIEvents.shared.addEventObserver(self) { [weak self] event, _ in
            guard event == .filterValuesChanged else { return }
            if Thread.isMainThread {
                self?.applyHeaderPolicy()
            } else {
                DispatchQueue.main.async { self?.applyHeaderPolicy() }
            }
        }
    }

    override func viewWillAppear(_ animated: Bool) {
        super.viewWillAppear(animated)  // rebuilds the header items
        isMinimizing = false
        applyHeaderPolicy()
    }

    /// A presented panel (`openChatModal`, avatar) went away: close button, swipe, the dismissal
    /// after deleting the conversation or after the feedback sheet, or the app dismissing it. The
    /// SDK only stops the poll timer there, and restarts it from any human-chat response (e.g. one
    /// in flight), so polling would carry on with no chat on screen. Same rule as an embedded close
    /// (`chatPanelGone`): suspend, unless another wrapper panel is on screen (allow, and restart in
    /// human chat; a sheet's dismissal gives its presenter no `viewWillAppear`, so an embedded chat
    /// under it would otherwise stay stopped). Minimize keeps polling, like the SDK.
    ///
    /// One main-queue hop later: after a swipe, UIKit calls the SDK's `presentationControllerDidDismiss`
    /// (which stops the timer) after `viewDidDisappear`, and a restart must come after that stop.
    override func viewDidDisappear(_ animated: Bool) {
        super.viewDidDisappear(animated)
        guard !isEmbedded, isDismissed else { return }
        let minimized = isMinimizing
        isMinimizing = false
        DispatchQueue.main.async { [weak self] in
            RNBoostAIModule.presentedPanelDismissed(
                minimized: minimized,
                anotherPanelVisible: RNBoostAIChatPanels.isAnotherPanelVisible(excluding: self))
        }
    }

    /// Being dismissed (or already dismissed), as opposed to covered by something it presented
    /// (file picker, in-app browser).
    private var isDismissed: Bool {
        var outermost: UIViewController = self
        while let parent = outermost.parent {
            outermost = parent
        }
        return outermost.isBeingDismissed || outermost.presentingViewController == nil
    }

    override func start(userToken: String? = nil, customPayload: AnyCodable? = nil) {
        hasStarted = true
        super.start(userToken: userToken, customPayload: customPayload)
    }

    /// Replays and observes the backend's conversation and sets `isBlocked` from the backend: from
    /// here on the panel has a conversation and input follows the SDK.
    override func startOrResumeConversation(conversationId: String? = nil) {
        isInputHeld = false
        super.startOrResumeConversation(conversationId: conversationId)
    }

    /// The SDK's Return key and submit button: Return reaches `sendText` without checking
    /// `isBlocked`, so a held panel refuses here as well.
    override func sendText() {
        guard !isInputHeld else { return }
        super.sendText()
    }

    /// The SDK's `startOrResumeConversation` calls this before deciding whether to send a command,
    /// and it sets `backend.userToken` from the config's `chatPanel.settings.userToken`. While
    /// attaching that would turn the replay into a RESUME (re-running `triggerActionOnResume`), so
    /// the token is left as `attachToConversation` set it.
    override func setBackendProperties(config: ChatConfig? = nil) {
        guard isAttaching else {
            super.setBackendProperties(config: config)
            return
        }
        let userToken = backend.userToken
        super.setBackendProperties(config: config)
        backend.userToken = userToken
    }

    // MARK: - Settings menu (view commands)

    /// `showSettings`: the SDK's `showMenu` adds another menu on top of an open one, and `hideMenu`
    /// only removes the newest, which would leave one that cannot be closed. While a menu fades out
    /// (`hideMenu` clears `menuViewController` only after its animation) this is a no-op too: a new
    /// menu would be dropped from `menuViewController` by that animation's completion.
    func showSettingsMenu() {
        guard menuViewController == nil else { return }
        showMenu()
    }

    /// `hideSettings`: only when a menu is open and not already fading out (a second `hideMenu`
    /// would publish `menuClosed` again).
    func hideSettingsMenu() {
        guard let menu = menuViewController, menu !== menuBeingHidden else { return }
        menuBeingHidden = menu
        hideMenu()
    }

    private weak var menuBeingHidden: MenuViewController?

    /// Opened with `startConversationOnLoad: false` and not started yet.
    var isWaitingForStart: Bool {
        return isViewLoaded && !hasStarted
    }

    // MARK: - Released waiting panels

    /// A waiting panel that `startPanelConversation` did not start (another panel sends the
    /// START/RESUME): show that conversation once it has messages, without sending a command.
    ///
    /// In SDK 1.3.5 a panel only replays the backend's messages, registers its message observer and
    /// unblocks input in `startOrResumeConversation`, so without this a released panel stays empty
    /// with input blocked (Android's released panels observe the backend regardless).
    func attachWhenConversationExists() {
        guard isWaitingForStart else { return }
        hasStarted = true
        if !backend.messages.isEmpty {
            attachToConversation()
            return
        }
        // The SDK appends a response to `messages` before it notifies observers.
        attachObserverToken = backend.addMessageObserver(self) { [weak self] message, _ in
            guard message != nil else { return }
            DispatchQueue.main.async { self?.attachToConversation() }
        }
    }

    private func attachToConversation() {
        guard !backend.messages.isEmpty else { return }
        attachObserverToken?.cancel()
        attachObserverToken = nil
        // What `start()` does before `startOrResumeConversation` (minus the stored-conversation
        // lookup, which only matters for a panel that sends a command).
        updateStyle(config: backend.config)
        setupEventListeners()
        isAttaching = true
        defer { isAttaching = false }
        RNBoostAIChatPanels.withoutUserToken(backend) {
            startOrResumeConversation(conversationId: nil)
        }
    }

    // MARK: - Header (isDialog)

    private static let sdkCloseAction = "_closeConversation"
    private static let sdkMinimizeAction = "minimizeSelf"
    private static let ownCloseAction = NSStringFromSelector(#selector(embeddedCloseTapped))
    private static let ownMinimizeAction = NSStringFromSelector(#selector(embeddedMinimizeTapped))

    /// The SDK adds close/minimize exactly when the panel is presented (`setupNavigationItems`).
    /// Presented panels keep them only in dialog mode; embedded panels (never "presented", see
    /// `presentingViewController`) get the wrapper's own close/minimize in dialog mode.
    private func applyHeaderPolicy() {
        var items = navigationItem.rightBarButtonItems ?? []
        let removed: Set<String> = isEmbedded || !isDialog
            ? [Self.sdkCloseAction, Self.sdkMinimizeAction, Self.ownCloseAction, Self.ownMinimizeAction]
            : [Self.ownCloseAction, Self.ownMinimizeAction]
        items.removeAll { !removed.isDisjoint(with: actions(of: $0)) }

        if isEmbedded && isDialog {
            var own = [barButtonItem(image: closeIconImage, action: #selector(embeddedCloseTapped))]
            let hideMinimizeButton = customConfig?.chatPanel?.header?.hideMinimizeButton
                ?? backend.config?.chatPanel?.header?.hideMinimizeButton
                ?? false
            if !hideMinimizeButton {
                own.append(barButtonItem(image: minimizeIconImage, action: #selector(embeddedMinimizeTapped)))
            }
            // Same position as the SDK's: first (right-most)
            items.insert(contentsOf: own, at: 0)
        }
        if !isEmbedded && isDialog {
            // The SDK's `minimizeSelf` is not overridable: note the tap next to it (adding the
            // same target/action again is a no-op).
            for item in items where actions(of: item).contains(Self.sdkMinimizeAction) {
                (item.customView as? UIButton)?.addTarget(self, action: #selector(presentedMinimizeTapped),
                                                         for: .touchUpInside)
            }
        }
        navigationItem.rightBarButtonItems = items
    }

    @objc func presentedMinimizeTapped() {
        isMinimizing = true
    }

    private func actions(of item: UIBarButtonItem) -> Set<String> {
        guard let button = item.customView as? UIButton else { return [] }
        return Set(button.actions(forTarget: self, forControlEvent: .touchUpInside) ?? [])
    }

    /// Same look as the SDK's (private) `createNavigationItem`.
    private func barButtonItem(image: UIImage?, action: Selector) -> UIBarButtonItem {
        let button = UIButton(type: .system)
        button.addTarget(self, action: action, for: .touchUpInside)
        button.setImage(image, for: .normal)
        button.frame = CGRect(x: 0, y: 0, width: 32, height: 44)
        let item = UIBarButtonItem(customView: button)
        if #available(iOS 26.0, *) {
            item.hidesSharedBackground = true
        }
        return item
    }

    /// Mirrors the SDK's `_closeConversation`: ask for conversation feedback first (when the config
    /// requests it and the user has written something), close when it is already showing.
    @objc private func embeddedCloseTapped() {
        if feedbackViewController == nil && shouldRequestFeedback {
            showConversationFeedbackInput()
        } else {
            onEmbeddedClose?()
        }
    }

    @objc private func embeddedMinimizeTapped() {
        onEmbeddedMinimize?()
    }

    private var shouldRequestFeedback: Bool {
        guard let config = backend.config else { return false }
        let requestFeedback = customConfig?.chatPanel?.settings?.requestFeedback
            ?? config.chatPanel?.settings?.requestFeedback
            ?? ChatConfig.Defaults.Settings.requestFeedback
        let hasClientMessages = backend.messages.contains { message in
            (message.response?.source ?? message.responses?.first?.source ?? .bot) == .client
        }
        return requestFeedback && hasClientMessages
    }

    /// The feedback sheet's close/back. Embedded dialog: closes the embedded chat (as the SDK's
    /// presented panel does). Otherwise the SDK's own handling.
    fileprivate func feedbackRequestedClose() {
        if isEmbedded && isDialog {
            onEmbeddedClose?()
        } else {
            closeConversation()
        }
    }

    // MARK: - ChatViewControllerDelegate (nil = the SDK's default views)

    func chatResponseView(backend: ChatBackend) -> ChatResponseView? {
        return nil
    }

    func menuViewController(backend: ChatBackend) -> MenuViewController? {
        return nil
    }

    func conversationFeedbackViewController(backend: ChatBackend) -> ConversationFeedbackViewController? {
        let feedbackVC = ConversationFeedbackViewController(backend: backend, customConfig: customConfig)
        feedbackVC.delegate = feedbackDelegate
        return feedbackVC
    }
}

/// Routes the feedback sheet's close to the panel (see `feedbackRequestedClose`).
private final class RNBoostAIFeedbackDelegate: ConversationFeedbackDelegate {
    private weak var panel: RNBoostAIChatViewController?

    init(panel: RNBoostAIChatViewController) {
        self.panel = panel
    }

    func hideFeedback() {
        panel?.hideFeedback()
    }

    func closeConversation() {
        panel?.feedbackRequestedClose()
    }
}

/// Presenting panels and the `startPanelConversation` registry. Main queue only.
enum RNBoostAIChatPanels {

    private static let waitingPanels = NSHashTable<RNBoostAIChatViewController>.weakObjects()
    private static let panels = NSHashTable<RNBoostAIChatViewController>.weakObjects()

    /// Every wrapper chat panel (embedded, modal, avatar), for `isAnotherPanelVisible`.
    static func register(_ panel: RNBoostAIChatViewController) {
        panels.add(panel)
    }

    /// Whether a wrapper chat panel other than `excluded` is on screen.
    static func isAnotherPanelVisible(excluding excluded: RNBoostAIChatViewController?) -> Bool {
        return panels.allObjects.contains { $0 !== excluded && $0.viewIfLoaded?.window != nil }
    }

    static func addWaiting(_ panel: RNBoostAIChatViewController) {
        waitingPanels.add(panel)
    }

    /// Start the conversation in ONE waiting panel — the one on screen if there are several — and
    /// release the others: starting each would send duplicate STARTs/RESUMEs. The released panels
    /// show the started conversation once it has messages (`attachWhenConversationExists`). Same rule
    /// as the Android wrapper. Returns whether a panel was started.
    @discardableResult
    static func startWaitingPanels(userToken: String?, customPayload: AnyCodable?) -> Bool {
        let panels = waitingPanels.allObjects.filter { $0.isWaitingForStart }
        waitingPanels.removeAllObjects()
        guard let panel = panels.last(where: { $0.viewIfLoaded?.window != nil }) ?? panels.last else {
            return false
        }
        panel.start(userToken: userToken, customPayload: customPayload)
        for released in panels where released !== panel {
            released.attachWhenConversationExists()
        }
        return true
    }

    /// Runs `body` with `backend.userToken` cleared, then restores it. The SDK's
    /// `startOrResumeConversation` only replays and observes (no command) when the backend has
    /// messages and no user token; with a token it always sends RESUME. (It also re-reads a config
    /// `userToken`, which the panel's `setBackendProperties` override skips while attaching.)
    /// Synchronous on the main queue, so no command can be built in between.
    static func withoutUserToken(_ backend: ChatBackend, _ body: () -> Void) {
        let userToken = backend.userToken
        backend.userToken = nil
        defer { backend.userToken = userToken }
        body()
    }

    /// Present a chat panel in a navigation controller (header with title, filter, menu) and
    /// publish `chatPanelOpened` once it is on screen, like the SDK's floating avatar.
    @discardableResult
    static func present(from presenter: UIViewController,
                        customConfig: ChatConfig?,
                        isDialog: Bool,
                        startConversationOnLoad: Bool,
                        presentationStyle: UIModalPresentationStyle) -> UIViewController {
        let chatVC = RNBoostAIChatViewController(customConfig: customConfig,
                                                 isEmbedded: false,
                                                 isDialog: isDialog,
                                                 startConversationOnLoad: startConversationOnLoad)
        let navVC = UINavigationController(rootViewController: chatVC)
        navVC.modalPresentationStyle = presentationStyle
        presenter.present(navVC, animated: true) {
            BoostUIEvents.shared.publishEvent(event: .chatPanelOpened)
        }
        return navVC
    }

    /// The top-most view controller of `window` (the root may already be presenting something).
    static func topViewController(of window: UIWindow?) -> UIViewController? {
        guard var top = window?.rootViewController else { return nil }
        while let presented = top.presentedViewController, !presented.isBeingDismissed {
            top = presented
        }
        return top
    }
}
