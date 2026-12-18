//
//  RNBoostAI.m
//  BoostAI React Native
//
//  Module registration for React Native
//

#import <React/RCTBridgeModule.h>
#import <React/RCTEventEmitter.h>
#import <React/RCTViewManager.h>

// Main Module. Subclasses RCTEventEmitter, which also exports the spec's
// `addListener:` / `removeListeners:` (required by NativeEventEmitter).
@interface RCT_EXTERN_REMAP_MODULE(BoostAI, RNBoostAIModule, RCTEventEmitter)

// Initialization & Configuration
RCT_EXTERN_METHOD(initialize:(NSString *)domain
                  resolve:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

RCT_EXTERN_METHOD(setCustomConfig:(NSDictionary *)config
                  resolve:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

RCT_EXTERN_METHOD(getConfig:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

RCT_EXTERN_METHOD(setLanguageCode:(NSString *)languageCode)

RCT_EXTERN_METHOD(setUserToken:(NSString *)userToken)

RCT_EXTERN_METHOD(setConversationId:(NSString *)conversationId)

RCT_EXTERN_METHOD(getConversationId:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

RCT_EXTERN_METHOD(setCertificatePinningEnabled:(BOOL)enabled)

RCT_EXTERN_METHOD(registerFont:(NSString *)name resourceId:(NSNumber *)resourceId)

RCT_EXTERN_METHOD(registerFontName:(NSString *)name fontName:(NSString *)fontName)

RCT_EXTERN_METHOD(setElementRenderer:(NSDictionary *)config)

// Backend properties
RCT_EXTERN_METHOD(setCustomPayload:(NSDictionary *)payload)
RCT_EXTERN_METHOD(setFilterValues:(NSArray *)values)
RCT_EXTERN_METHOD(setReference:(NSString *)reference)
RCT_EXTERN_METHOD(setVanId:(NSNumber *)vanId)
RCT_EXTERN_METHOD(setSkill:(NSString *)skill)
RCT_EXTERN_METHOD(setPollInterval:(NSNumber *)intervalMs)
RCT_EXTERN_METHOD(setClean:(BOOL)clean)
RCT_EXTERN_METHOD(setAllowDeleteConversation:(BOOL)allow)
RCT_EXTERN_METHOD(setAllowAutomaticResetConversationState:(BOOL)allow)
RCT_EXTERN_METHOD(setMaxInputChars:(NSNumber *)maxChars)
RCT_EXTERN_METHOD(setPrivacyPolicyUrl:(NSString *)url)
RCT_EXTERN_METHOD(setAcceptLanguageHeader:(NSString *)header)

// Secure chat
RCT_EXTERN_METHOD(loginEvent:(NSString *)userToken
                  resolve:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

// Conversation Control
RCT_EXTERN_METHOD(start:(NSDictionary *)options
                  resolve:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

RCT_EXTERN_METHOD(stop:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

RCT_EXTERN_METHOD(resume:(NSDictionary *)options
                  resolve:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

RCT_EXTERN_METHOD(deleteConversation:(RCTPromiseResolveBlock)resolve
                              reject:(RCTPromiseRejectBlock)reject)

RCT_EXTERN_METHOD(resetConversation)

// Messaging
RCT_EXTERN_METHOD(sendMessage:(NSString *)text
                  resolve:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

RCT_EXTERN_METHOD(actionButton:(NSString *)buttonId
                  resolve:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

RCT_EXTERN_METHOD(urlButton:(NSString *)buttonId
                  resolve:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

RCT_EXTERN_METHOD(triggerAction:(NSString *)actionId
                  resolve:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

RCT_EXTERN_METHOD(sendSmartReply:(NSString *)value
                  resolve:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

RCT_EXTERN_METHOD(sendHumanChatMessage:(NSString *)value
                  resolve:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

RCT_EXTERN_METHOD(clientTyping:(NSString *)value
                  resolve:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

// Feedback
RCT_EXTERN_METHOD(sendFeedback:(NSString *)messageId
                  value:(NSNumber *)value
                  resolve:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

RCT_EXTERN_METHOD(sendConversationFeedback:(NSNumber *)rating
                  text:(NSString *)text
                  resolve:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

// Human Chat
RCT_EXTERN_METHOD(poll:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

RCT_EXTERN_METHOD(pollStop:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

RCT_EXTERN_METHOD(startPolling)

RCT_EXTERN_METHOD(stopPolling)

RCT_EXTERN_METHOD(suspendPolling)

RCT_EXTERN_METHOD(allowPolling)

RCT_EXTERN_METHOD(isInHumanChat:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

// Files
RCT_EXTERN_METHOD(sendFiles:(NSArray *)files
                  message:(NSString *)message
                  resolve:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

// Download
RCT_EXTERN_METHOD(downloadConversation:(NSString *)userToken
                  resolve:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

// State
RCT_EXTERN_METHOD(getMessages:(RCTPromiseResolveBlock)resolve
                  reject:(RCTPromiseRejectBlock)reject)

// UI
RCT_EXTERN_METHOD(openChatModal:(NSDictionary *)customConfig options:(NSDictionary *)options)

RCT_EXTERN_METHOD(startPanelConversation:(NSDictionary *)options)

RCT_EXTERN_METHOD(setUrlHandling:(NSDictionary *)config)

@end

// View Managers
@interface RCT_EXTERN_MODULE(BoostAIChatViewManager, RCTViewManager)
RCT_EXPORT_VIEW_PROPERTY(isDialog, BOOL)
RCT_EXPORT_VIEW_PROPERTY(showHeader, BOOL)
RCT_EXPORT_VIEW_PROPERTY(startConversationOnLoad, BOOL)
RCT_EXTERN_METHOD(close:(nonnull NSNumber *)reactTag)
RCT_EXTERN_METHOD(showSettings:(nonnull NSNumber *)reactTag)
RCT_EXTERN_METHOD(hideSettings:(nonnull NSNumber *)reactTag)
RCT_EXTERN_METHOD(showFeedback:(nonnull NSNumber *)reactTag)
RCT_EXTERN_METHOD(hideFeedback:(nonnull NSNumber *)reactTag)
@end

@interface RCT_EXTERN_MODULE(BoostAIAvatarViewManager, RCTViewManager)
RCT_EXPORT_VIEW_PROPERTY(startConversationOnLoad, BOOL)
@end
