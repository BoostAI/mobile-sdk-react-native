//
//  RNBoostAIElementRenderer.swift
//  BoostAI React Native
//
//  Custom element rendering (`BoostAI.setElementRenderer`): message elements that match the JS
//  config are rendered by a React Native component hosted in the native chat panels.
//

import Foundation
import UIKit
import React
import BoostAI

/// Which message elements a React Native component renders (`ElementRendererConfig` in TS).
struct RNBoostAIElementRendererConfig: Equatable {
    static let defaultElementTypes: Set<String> = ["json"]

    /// Name the component was registered under with `AppRegistry.registerComponent`
    let componentName: String
    /// Element types to render, as the names JS sees in `Element.type`
    let elementTypes: Set<String>
    /// For `json` elements only: the `payload.json.type` values to render; nil = all
    let jsonTypes: Set<String>?

    /// Parse the object JS passes to `setElementRenderer`. Nil without a `componentName`. A missing
    /// `elementTypes` means `['json']`; an explicit empty list matches nothing (same as Android).
    init?(dictionary: [String: Any]) {
        guard let name = (dictionary["componentName"] as? String)?.trimmingCharacters(in: .whitespacesAndNewlines),
              !name.isEmpty else { return nil }
        componentName = name
        if let types = dictionary["elementTypes"] as? [Any] {
            elementTypes = Set(types.compactMap { ($0 as? String)?.lowercased() })
        } else {
            elementTypes = RNBoostAIElementRendererConfig.defaultElementTypes
        }
        if let types = dictionary["jsonTypes"] as? [Any] {
            jsonTypes = Set(types.compactMap { $0 as? String })
        } else {
            jsonTypes = nil
        }
    }

    /// Whether `element` is rendered by the component rather than by the SDK.
    func matches(_ element: Element) -> Bool {
        // `ElementType.rawValue` is the name RNBoostAIMessageConverter emits, so JS and native agree
        guard elementTypes.contains(element.type.rawValue) else { return false }
        guard element.type == .json, let jsonTypes = jsonTypes else { return true }
        guard let jsonType = RNBoostAIElementRendererConfig.jsonType(of: element) else { return false }
        return jsonTypes.contains(jsonType)
    }

    /// `payload.json.type` when it is a string.
    static func jsonType(of element: Element) -> String? {
        guard let data = element.payload.json,
              let object = try? JSONSerialization.jsonObject(with: data, options: .fragmentsAllowed) as? [String: Any] else {
            return nil
        }
        return object["type"] as? String
    }
}

/// The element renderer set from JS, shared by every chat panel the wrapper creates (embedded
/// `BoostAIChatView`, `openChatModal`, `BoostAIAvatarView`). It is their
/// `chatResponseViewDataSource`, consulted each time the SDK builds a response view, so a change
/// applies to messages rendered from then on; elements already on screen keep their rendering.
/// Main queue only.
final class RNBoostAIElementRenderer: NSObject, ChatResponseViewDataSource {

    static let shared = RNBoostAIElementRenderer()

    private(set) var config: RNBoostAIElementRendererConfig?

    /// Who set `config`: a JS reload must not clear a renderer the new runtime already set.
    private weak var owner: AnyObject?

    /// Creates the Fabric surfaces. React Native hands it to modules that implement
    /// `setSurfacePresenter:`, but in RN 0.83 only to TurboModules: legacy (interop) modules like
    /// this one are created with `+new` and never get it. Then it is looked up from the app's root
    /// surface (see `rootSurfacePresenter`). Weak: a reload replaces it.
    weak var surfacePresenter: RCTSurfacePresenterStub?

    private var currentSurfacePresenter: RCTSurfacePresenterStub? {
        if let presenter = surfacePresenter {
            return presenter
        }
        let presenter = RNBoostAIElementRenderer.rootSurfacePresenter()
        surfacePresenter = presenter
        return presenter
    }

    /// The `RCTSurfacePresenter` behind the app's React Native root view. Every Fabric surface of
    /// one React Native instance shares it; `RCTFabricSurface` keeps it in its private
    /// `_surfacePresenter` ivar (there is no public accessor in RN 0.83, and no public way to reach
    /// the `RCTHost` from a library). Read with `object_getIvar`, which also loads weak ivars; nil
    /// when the ivar is gone (a future RN version), which falls back to the SDK's rendering.
    private static let createSurfaceSelector = NSSelectorFromString("createFabricSurfaceForModuleName:initialProperties:")

    static func rootSurfacePresenter() -> RCTSurfacePresenterStub? {
        let windows = UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .flatMap { $0.windows }
        for window in windows {
            guard let surface = surface(in: window.rootViewController?.view, depth: 3) as? NSObject,
                  let ivar = class_getInstanceVariable(type(of: surface), "_surfacePresenter"),
                  let presenter = object_getIvar(surface, ivar) as? NSObject,
                  presenter.responds(to: createSurfaceSelector) else { continue }
            // `RCTSurfacePresenter` adopts the protocol in a category of another pod; Swift's
            // `as?` to the protocol fails for it, so check the method and reinterpret the reference.
            return unsafeBitCast(presenter, to: RCTSurfacePresenterStub.self)
        }
        return nil
    }

    private static func surface(in view: UIView?, depth: Int) -> RCTSurfaceProtocol? {
        guard let view = view else { return nil }
        if let hostingView = view as? RCTSurfaceHostingView {
            return hostingView.surface
        }
        if let surfaceView = view as? RCTSurfaceView, let surface = surfaceView.surface {
            return surface
        }
        guard depth > 0 else { return nil }
        for subview in view.subviews {
            if let surface = surface(in: subview, depth: depth - 1) {
                return surface
            }
        }
        return nil
    }

    func set(_ config: RNBoostAIElementRendererConfig?, owner: AnyObject?) {
        self.config = config
        self.owner = config == nil ? nil : owner
    }

    func clearIfOwned(by owner: AnyObject) {
        if self.owner === owner {
            set(nil, owner: nil)
        }
    }

    /// Initial props of the component: the element converted exactly like in `APIMessage`. The iOS
    /// SDK does not tell the data source which response the element belongs to, nor its source.
    static func initialProperties(for element: Element) -> [String: Any] {
        return [
            "element": RNBoostAIMessageConverter.elementToDictionary(element),
            "responseId": NSNull(),
            "isClient": NSNull(),
        ]
    }

    // MARK: - ChatResponseViewDataSource

    func messageViewFor(element: Element) -> UIView? {
        guard let config = config, config.matches(element) else { return nil }
        guard let presenter = currentSurfacePresenter else {
            NSLog("[BoostAI] setElementRenderer: no React Native surface presenter found (New Architecture required); rendering the element with the SDK")
            return nil
        }
        let surface = presenter.createFabricSurface(forModuleName: config.componentName,
                                                    initialProperties: RNBoostAIElementRenderer.initialProperties(for: element))
        return RNBoostAIElementView(surface: surface, presenter: presenter)
    }
}

/// A React Native surface inside a chat message: as wide as the SDK's widest message
/// (`messageMaxWidthMultiplier` of the response view, like carousels and cards) and as tall as the
/// component's content. The surface is stopped when the view is deallocated (the SDK discards
/// response views when a conversation is deleted or the panel goes away).
///
/// Height: `RCTFabricSurface` never reports an intrinsic size (its `intrinsicSize` stays zero and
/// `surface:didChangeIntrinsicSize:` is never sent), so the content is measured with
/// `sizeThatFitsMinimumSize:maximumSize:` at the current width after every mount of this surface
/// (`RCTSurfacePresenterObserver`) and whenever the width changes.
final class RNBoostAIElementView: UIView, RCTSurfacePresenterObserver {

    private let surface: RCTSurfaceProtocol
    private weak var presenter: RCTSurfacePresenterStub?
    private let hostingView: RCTSurfaceHostingView
    private var widthConstraint: NSLayoutConstraint?
    private var heightConstraint: NSLayoutConstraint!
    private var measuredWidth: CGFloat = 0

    init(surface: RCTSurfaceProtocol, presenter: RCTSurfacePresenterStub) {
        self.surface = surface
        self.presenter = presenter
        // Exact width (from the bounds Auto Layout gives it), undefined height
        hostingView = RCTSurfaceHostingView(surface: surface, sizeMeasureMode: .widthExact)
        super.init(frame: .zero)

        translatesAutoresizingMaskIntoConstraints = false
        backgroundColor = .clear
        hostingView.backgroundColor = .clear
        hostingView.translatesAutoresizingMaskIntoConstraints = false
        addSubview(hostingView)
        NSLayoutConstraint.activate([
            hostingView.topAnchor.constraint(equalTo: topAnchor),
            hostingView.leadingAnchor.constraint(equalTo: leadingAnchor),
            hostingView.trailingAnchor.constraint(equalTo: trailingAnchor),
            hostingView.bottomAnchor.constraint(equalTo: bottomAnchor),
        ])

        heightConstraint = heightAnchor.constraint(equalToConstant: 0)
        heightConstraint.isActive = true
        // Until the view is inside a response view: the SDK's own fallback for full-width elements
        let fallbackWidth = widthAnchor.constraint(equalToConstant: UIScreen.main.bounds.width * 0.65)
        fallbackWidth.priority = .defaultLow
        fallbackWidth.isActive = true

        presenter.add(self)
        surface.start()
    }

    required init?(coder: NSCoder) {
        fatalError("init(coder:) is not supported")
    }

    deinit {
        presenter?.remove(self)
    }

    override func didMoveToSuperview() {
        super.didMoveToSuperview()
        widthConstraint?.isActive = false
        widthConstraint = nil
        guard let responseView = enclosingResponseView else { return }
        let constraint = widthAnchor.constraint(equalTo: responseView.widthAnchor,
                                                multiplier: responseView.messageMaxWidthMultiplier)
        constraint.isActive = true
        widthConstraint = constraint
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        if bounds.width > 0 && bounds.width != measuredWidth {
            measuredWidth = bounds.width
            updateHeight()
        }
    }

    // MARK: - RCTSurfacePresenterObserver (main queue)

    func didMountComponents(withRootTag rootTag: Int) {
        guard rootTag == surface.rootTag else { return }
        if Thread.isMainThread {
            updateHeight()
        } else {
            DispatchQueue.main.async { [weak self] in self?.updateHeight() }
        }
    }

    private func updateHeight() {
        let width = bounds.width
        guard width > 0 else { return }
        let size = surface.sizeThatFitsMinimumSize(CGSize(width: width, height: 0),
                                                   maximumSize: CGSize(width: width, height: .greatestFiniteMagnitude))
        let height = ceil(size.height)
        guard height.isFinite, height != heightConstraint.constant else { return }
        let grewFromEmpty = heightConstraint.constant == 0 && height > 0
        heightConstraint.constant = height
        // Lay the conversation out again (the stack views size from their arranged subviews)
        var ancestor: UIView? = self
        while let view = ancestor {
            view.setNeedsLayout()
            ancestor = view.superview
            if view is UIScrollView { break }
        }
        if grewFromEmpty {
            // Like the SDK does for its own elements: keep the newest message in view
            DispatchQueue.main.async { [weak self] in
                self?.enclosingChatViewController?.scrollToEnd(animated: true)
            }
        }
    }

    private var enclosingResponseView: ChatResponseView? {
        var view = superview
        while let current = view {
            if let responseView = current as? ChatResponseView { return responseView }
            view = current.superview
        }
        return nil
    }

    private var enclosingChatViewController: ChatViewController? {
        var responder: UIResponder? = next
        while let current = responder {
            if let chatVC = current as? ChatViewController { return chatVC }
            responder = current.next
        }
        return nil
    }
}
