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

    private func withChatViewController(_ reactTag: NSNumber, _ action: @escaping (ChatViewController) -> Void) {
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
        withChatViewController(reactTag) { $0.showMenu() }
    }

    @objc
    func hideSettings(_ reactTag: NSNumber) {
        withChatViewController(reactTag) { $0.hideMenu() }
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

class RNChatViewContainer: UIView {
    var chatViewController: ChatViewController?
    private weak var parentViewController: UIViewController?
    private var isClosed = false

    override func didMoveToWindow() {
        super.didMoveToWindow()

        if window != nil && chatViewController == nil && !isClosed {
            setupChatViewController()
        }
    }

    /// Same behaviour as Android: remove the embedded chat (the view stays mounted but empty;
    /// unmount it or mount a new one to show the chat again), stop polling and publish
    /// `chatPanelClosed`. `ChatViewController.closeConversation()` is not used because for a
    /// child view controller `presentingViewController` is the presenter of the *host* screen, so
    /// inside a modally presented RN screen it would dismiss that screen.
    func closeChat() {
        guard chatViewController != nil else { return }
        isClosed = true
        teardownChatViewController()
        ChatBackend.shared.stopPolling()
        BoostUIEvents.shared.publishEvent(event: .chatPanelClosed)
    }

    private func teardownChatViewController() {
        guard let chatVC = chatViewController else { return }
        chatVC.willMove(toParent: nil)
        chatVC.view.removeFromSuperview()
        chatVC.removeFromParent()
        chatViewController = nil
    }

    private func setupChatViewController() {
        // Find parent view controller
        var responder: UIResponder? = next
        while responder != nil {
            if let viewController = responder as? UIViewController {
                parentViewController = viewController
                break
            }
            responder = responder?.next
        }

        guard let parentVC = parentViewController else {
            NSLog("[BoostAI] BoostAIChatView: could not find a parent view controller")
            return
        }

        // Create ChatViewController with the custom config set from JS (if any).
        let chatVC = ChatViewController(backend: ChatBackend.shared,
                                        customConfig: RNBoostAIModule.sharedCustomConfig)

        // Add as child view controller
        parentVC.addChild(chatVC)
        addSubview(chatVC.view)

        chatVC.view.translatesAutoresizingMaskIntoConstraints = false
        NSLayoutConstraint.activate([
            chatVC.view.topAnchor.constraint(equalTo: topAnchor),
            chatVC.view.leadingAnchor.constraint(equalTo: leadingAnchor),
            chatVC.view.trailingAnchor.constraint(equalTo: trailingAnchor),
            chatVC.view.bottomAnchor.constraint(equalTo: bottomAnchor)
        ])

        chatVC.didMove(toParent: parentVC)
        chatViewController = chatVC
        // The embedded panel publishes no chatPanelOpened; it is visible now, so lift a polling
        // suspension like the other chat panels do.
        RNBoostAIModule.chatPanelBecameVisible()
    }

    override func removeFromSuperview() {
        teardownChatViewController()
        super.removeFromSuperview()
    }
}

@objc(BoostAIAvatarViewManager)
class BoostAIAvatarViewManager: RCTViewManager {

    override static func requiresMainQueueSetup() -> Bool {
        return true
    }

    /// `AgentAvatarView` installs its own tap recognizer that presents the chat from the top-most
    /// view controller and publishes `chatPanelOpened`, so no extra handling is needed here.
    override func view() -> UIView! {
        return AgentAvatarView(backend: ChatBackend.shared,
                               customConfig: RNBoostAIModule.sharedCustomConfig)
    }
}
