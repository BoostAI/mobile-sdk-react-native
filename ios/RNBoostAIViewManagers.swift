//
//  RNBoostAIViewManagers.swift
//  BoostAI React Native
//
//  View managers for ChatViewController and AgentAvatarView
//

import Foundation
import React
import BoostAI

@objc(BoostAIChatViewManager)
class BoostAIChatViewManager: RCTViewManager {

    override static func requiresMainQueueSetup() -> Bool {
        return true
    }

    override func view() -> UIView! {
        let container = RNChatViewContainer()
        return container
    }

    private func withContainer(_ reactTag: NSNumber, _ action: @escaping (RNChatViewContainer) -> Void) {
        // Look the view up through the UI manager rather than the block's `viewRegistry`: in the
        // bridgeless interop layer that registry is an NSDictionary subclass that only implements
        // `objectForKey:`, and Swift's bridging to `[NSNumber: UIView]` copies it as empty.
        bridge.uiManager.addUIBlock { uiManager, _ in
            guard let view = uiManager?.view(forReactTag: reactTag) as? RNChatViewContainer else { return }
            action(view)
        }
    }

    private func withChatViewController(_ reactTag: NSNumber, _ action: @escaping (RNBoostAIChatViewController) -> Void) {
        withContainer(reactTag) { view in
            if let chatVC = view.chatViewController {
                action(chatVC)
            }
        }
    }

    @objc
    func close(_ reactTag: NSNumber) {
        withContainer(reactTag) { $0.closeChat() }
    }

    @objc
    func showSettings(_ reactTag: NSNumber) {
        withChatViewController(reactTag) { $0.showSettingsMenu() }
    }

    @objc
    func hideSettings(_ reactTag: NSNumber) {
        withChatViewController(reactTag) { $0.hideSettingsMenu() }
    }

    @objc
    func showFeedback(_ reactTag: NSNumber) {
        withChatViewController(reactTag) { $0.showFeedback() }
    }

    @objc
    func hideFeedback(_ reactTag: NSNumber) {
        withChatViewController(reactTag) { $0.hideFeedback() }
    }
}

/// The native view behind `<BoostAIChatView>`: embeds the chat panel (a `UINavigationController`
/// around `RNBoostAIChatViewController`, so the SDK's header with title, filter picker and menu
/// is there) as a child of the nearest view controller.
class RNChatViewContainer: UIView {
    /// The chat panel; target of the view commands.
    private(set) var chatViewController: RNBoostAIChatViewController?
    private var navigationController: UINavigationController?
    private var isClosed = false

    /// Show close and minimize in the header (minimize hidden by `header.hideMinimizeButton`).
    @objc var isDialog: Bool = false {
        didSet { chatViewController?.isDialog = isDialog }
    }

    /// Show the header (title, filter picker, menu).
    @objc var showHeader: Bool = true {
        didSet { navigationController?.setNavigationBarHidden(!showHeader, animated: false) }
    }

    /// Start (or resume) the conversation when the chat appears; false waits for
    /// `startPanelConversation`. Read when the chat is created (props arrive before that).
    @objc var startConversationOnLoad: Bool = true

    override func didMoveToWindow() {
        super.didMoveToWindow()

        if window != nil && chatViewController == nil && !isClosed {
            setupChatViewController()
        }
    }

    /// Same behaviour as Android: remove the embedded chat (the view stays mounted but empty;
    /// unmount it or mount a new one to show the chat again), suspend polling (unless another chat
    /// panel is on screen) and publish `chatPanelClosed`. Also what the header's close button does
    /// in dialog mode.
    func closeChat() {
        guard let chatVC = chatViewController else { return }
        isClosed = true
        teardownChatViewController()
        RNBoostAIModule.chatPanelGone(anotherPanelVisible: RNBoostAIChatPanels.isAnotherPanelVisible(excluding: chatVC))
        BoostUIEvents.shared.publishEvent(event: .chatPanelClosed)
    }

    /// The header's minimize button (dialog mode): like the SDK's minimize, the chat goes away
    /// and the conversation (and human-chat polling) carries on, also when the view is unmounted
    /// afterwards.
    private func minimizeChat() {
        guard chatViewController != nil else { return }
        isClosed = true
        teardownChatViewController()
        BoostUIEvents.shared.publishEvent(event: .chatPanelMinimized)
    }

    private func teardownChatViewController() {
        guard let navVC = navigationController else { return }
        navVC.willMove(toParent: nil)
        navVC.view.removeFromSuperview()
        navVC.removeFromParent()
        navigationController = nil
        chatViewController = nil
    }

    private func setupChatViewController() {
        var responder: UIResponder? = next
        var parentVC: UIViewController?
        while let current = responder {
            if let viewController = current as? UIViewController {
                parentVC = viewController
                break
            }
            responder = current.next
        }

        guard let parentVC = parentVC else {
            NSLog("[BoostAI] BoostAIChatView: could not find a parent view controller")
            return
        }

        // The custom config set from JS (if any).
        let chatVC = RNBoostAIChatViewController(customConfig: RNBoostAIModule.sharedCustomConfig,
                                                 isEmbedded: true,
                                                 isDialog: isDialog,
                                                 startConversationOnLoad: startConversationOnLoad)
        chatVC.onEmbeddedClose = { [weak self] in self?.closeChat() }
        chatVC.onEmbeddedMinimize = { [weak self] in self?.minimizeChat() }
        let navVC = UINavigationController(rootViewController: chatVC)
        navVC.setNavigationBarHidden(!showHeader, animated: false)

        parentVC.addChild(navVC)
        addSubview(navVC.view)

        navVC.view.translatesAutoresizingMaskIntoConstraints = false
        NSLayoutConstraint.activate([
            navVC.view.topAnchor.constraint(equalTo: topAnchor),
            navVC.view.leadingAnchor.constraint(equalTo: leadingAnchor),
            navVC.view.trailingAnchor.constraint(equalTo: trailingAnchor),
            navVC.view.bottomAnchor.constraint(equalTo: bottomAnchor)
        ])

        navVC.didMove(toParent: parentVC)
        navigationController = navVC
        chatViewController = chatVC
        // The embedded panel publishes no chatPanelOpened; it is visible now, so lift a polling
        // suspension like the other chat panels do.
        RNBoostAIModule.chatPanelBecameVisible()
    }

    /// Unmounted. The SDK has no disappear hook that stops polling for a panel that is not
    /// presented, so a chat still showing here is treated like a close (without the event).
    override func removeFromSuperview() {
        if let chatVC = chatViewController {
            teardownChatViewController()
            RNBoostAIModule.chatPanelGone(anotherPanelVisible: RNBoostAIChatPanels.isAnotherPanelVisible(excluding: chatVC))
        }
        super.removeFromSuperview()
    }
}

@objc(BoostAIAvatarViewManager)
class BoostAIAvatarViewManager: RCTViewManager {

    override static func requiresMainQueueSetup() -> Bool {
        return true
    }

    override func view() -> UIView! {
        return RNAvatarViewContainer()
    }
}

/// The native view behind `<BoostAIAvatarView>`: the SDK's `AgentAvatarView` (look and size) with
/// the wrapper's own tap handling. `AgentAvatarView` builds a plain `ChatViewController` in
/// `didTapIcon` and cannot be subclassed (not `open`), so its own recognizer is disabled (user
/// interaction off) and this container opens the wrapper's chat panel instead: element renderer,
/// URL handling, `startConversationOnLoad`, and the custom config current at tap time.
class RNAvatarViewContainer: UIView {

    /// Start the conversation when the chat opens; false waits for `startPanelConversation`.
    @objc var startConversationOnLoad: Bool = true

    private let avatarView: AgentAvatarView
    /// The chat this avatar opened, while it is presented: one tap opens exactly one chat.
    private weak var openedPanel: UIViewController?

    init() {
        avatarView = AgentAvatarView(backend: ChatBackend.shared, customConfig: nil)
        super.init(frame: .zero)

        avatarView.isUserInteractionEnabled = false
        avatarView.isAccessibilityElement = false
        avatarView.translatesAutoresizingMaskIntoConstraints = false
        addSubview(avatarView)
        NSLayoutConstraint.activate([
            avatarView.topAnchor.constraint(equalTo: topAnchor),
            avatarView.leadingAnchor.constraint(equalTo: leadingAnchor),
            avatarView.trailingAnchor.constraint(equalTo: trailingAnchor),
            avatarView.bottomAnchor.constraint(equalTo: bottomAnchor)
        ])

        addGestureRecognizer(UITapGestureRecognizer(target: self, action: #selector(didTap)))
        isAccessibilityElement = true
        accessibilityTraits = .button
        accessibilityLabel = avatarView.accessibilityLabel
    }

    required init?(coder: NSCoder) {
        fatalError("init(coder:) is not supported")
    }

    @objc private func didTap() {
        if let panel = openedPanel, panel.presentingViewController != nil {
            return
        }
        guard let presenter = RNBoostAIChatPanels.topViewController(of: window) else { return }
        // Like the SDK's avatar: a sheet with close and minimize.
        openedPanel = RNBoostAIChatPanels.present(from: presenter,
                                                  customConfig: RNBoostAIModule.sharedCustomConfig,
                                                  isDialog: true,
                                                  startConversationOnLoad: startConversationOnLoad,
                                                  presentationStyle: .automatic)
    }
}
