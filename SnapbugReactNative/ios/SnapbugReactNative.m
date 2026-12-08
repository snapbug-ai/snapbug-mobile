#import "SnapbugReactNative.h"
#import <SnapbugSDK/SnapbugSDK.h>

#pragma mark - Bridge Listener Wrappers

@interface SnapbugMessageListenerWrapper : NSObject <SSDKSnapbugBridgeMessageListener>
@property (nonatomic, copy) void (^handler)(NSString *, NSString *, NSString *);
@end

@implementation SnapbugMessageListenerWrapper
- (void)onMessageReceivedPlugin:(NSString *)plugin method:(NSString *)method body:(NSString *)body {
    if (self.handler) self.handler(plugin, method, body);
}
@end

@interface SnapbugConnectionListenerWrapper : NSObject <SSDKSnapbugBridgeConnectionListener>
@property (nonatomic, copy) void (^handler)(void);
@end

@implementation SnapbugConnectionListenerWrapper
- (void)onConnected {
    if (self.handler) self.handler();
}
@end

#pragma mark - SnapbugReactNative

@implementation SnapbugReactNative {
    BOOL _hasListeners;
    BOOL _messageListenerRegistered;
}

RCT_EXPORT_MODULE()

+ (BOOL)requiresMainQueueSetup {
    return NO;
}

- (NSArray<NSString *> *)supportedEvents {
    return @[@"onSnapbugEvent"];
}

- (void)startObserving {
    _hasListeners = YES;
    [self registerBridgeListeners];
}

- (void)stopObserving {
    _hasListeners = NO;
}

#pragma mark - Public API

/**
 * Boots the native SDK with every plugin installed, so a React Native app needs no Swift of
 * its own: `Snapbug.start()` in JS is the whole integration.
 *
 * Previously the module only bridged an SDK someone else had already started, and every host
 * app had to paste ~35 lines of `startSnapbug(...)` into its AppDelegate. Getting it wrong
 * left the module silently inert, since every method here no-ops on a nil instance.
 *
 * Resolves NO when the SDK was already running (a host that still starts it itself keeps
 * working, and a repeated call is harmless).
 */
RCT_EXPORT_METHOD(start:(NSDictionary *)options
                  resolver:(RCTPromiseResolveBlock)resolve
                  rejecter:(RCTPromiseRejectBlock)reject) {
    if ([self snapbugInstance] != nil) {
        resolve(@NO);
        return;
    }

    NSString *serverHost = [self optionalString:options[@"serverHost"]];
    NSString *projectKey = [self optionalString:options[@"projectKey"]];
    BOOL enabled = [self boolOption:options[@"enabled"] fallback:YES];
    BOOL catchFatalErrors = [self boolOption:options[@"catchFatalErrors"] fallback:YES];
    BOOL collectTimeline = [self boolOption:options[@"collectTimeline"] fallback:YES];
    int32_t timelineMaxEvents = (int32_t)[self intOption:options[@"timelineMaxEvents"] fallback:200];
    int32_t timelineMaxAgeSeconds = (int32_t)[self intOption:options[@"timelineMaxAgeSeconds"] fallback:60];
    NSString *appVersion = [self optionalString:options[@"appVersion"]]
        ?: [NSBundle mainBundle].infoDictionary[@"CFBundleShortVersionString"];
    // registerHomeScreenShortcut is deliberately not read here. Registering the icon is only
    // half of it — the tap arrives at the app delegate's performActionForShortcutItem, which a
    // module cannot claim without the host wiring it up. Registering alone would add a menu
    // entry that does nothing. Android-only, and documented as such.

    [SSDKSnapbugConfigurationKt startSnapbugContext:[[SSDKSnapbugContext alloc] init]
                                              block:^(SSDKSnapbugConfiguration *config) {
        if (serverHost) config.serverHost = serverHost;
        config.projectKey = projectKey;
        [config installFactory:SSDKSnapbugDebugFeedback.shared configure:^(id<SSDKSnapbugPluginConfig> c) {}];
        [config installFactory:SSDKSnapbugAnalytics.shared configure:^(id<SSDKSnapbugPluginConfig> c) {}];
        [config installFactory:SSDKSnapbugCrashReporter.shared configure:^(id<SSDKSnapbugPluginConfig> c) {
            // Cast through NSObject: the protocol type alone does not declare isKindOfClass:.
            if ([(NSObject *)c isKindOfClass:[SSDKSnapbugCrashReporterConfig class]]) {
                ((SSDKSnapbugCrashReporterConfig *)c).catchFatalErrors = catchFatalErrors;
            }
        }];
        [config installFactory:SSDKSnapbugDevice.shared configure:^(id<SSDKSnapbugPluginConfig> c) {}];
        [config installFactory:SSDKSnapbugNetwork.shared configure:^(id<SSDKSnapbugPluginConfig> c) {}];
        [config installFactory:SSDKSnapbugLogs.shared configure:^(id<SSDKSnapbugPluginConfig> c) {}];
        [config installFactory:SSDKSnapbugPerformance.shared configure:^(id<SSDKSnapbugPluginConfig> c) {}];
        [config installFactory:SSDKSnapbugFiles.shared configure:^(id<SSDKSnapbugPluginConfig> c) {}];
        [config installFactory:SSDKSnapbugPreferences.shared configure:^(id<SSDKSnapbugPluginConfig> c) {}];
        [config installFactory:SSDKSnapbugDashboard.shared configure:^(id<SSDKSnapbugPluginConfig> c) {}];
    }];

    // shakeToOpen / shakeSensitivity are deliberately not read from options — flag
    // plumbing to React Native is out of scope for shake-to-open. SDK defaults apply.
    SSDKDebugFeedbackConfig *overlayConfig =
        [[SSDKDebugFeedbackConfig alloc] initWithEnabled:enabled
                                     screenNameProvider:nil
                                        collectTimeline:collectTimeline
                                      timelineMaxEvents:timelineMaxEvents
                                  timelineMaxAgeSeconds:timelineMaxAgeSeconds
                                             appVersion:appVersion
                                            shakeToOpen:YES
                                       shakeSensitivity:SSDKShakeSensitivity.medium
                                  maxReportStorageBytes:SSDKDebugFeedbackConfigCompanion.shared.DEFAULT_MAX_REPORT_STORAGE_BYTES];
    dispatch_async(dispatch_get_main_queue(), ^{
        [SSDKSnapbugDebugFeedbackIos.shared startConfig:overlayConfig];
    });

    // JS calls addListener before start, so registerBridgeListeners found no instance to
    // attach to. Now that there is one, attach.
    [self registerBridgeListeners];
    resolve(@YES);
}

- (NSString *)optionalString:(id)value {
    return [value isKindOfClass:[NSString class]] ? (NSString *)value : nil;
}

- (BOOL)boolOption:(id)value fallback:(BOOL)fallback {
    return [value isKindOfClass:[NSNumber class]] ? [(NSNumber *)value boolValue] : fallback;
}

- (NSInteger)intOption:(id)value fallback:(NSInteger)fallback {
    return [value isKindOfClass:[NSNumber class]] ? [(NSNumber *)value integerValue] : fallback;
}

RCT_EXPORT_METHOD(sendMessage:(NSString *)plugin method:(NSString *)method body:(NSString *)body) {
    SSDKSnapbug *snapbug = [self snapbugInstance];
    if (snapbug) {
        [snapbug sendPluginMessagePlugin:plugin method:method body:body];
    }
}

RCT_EXPORT_METHOD(updateServerHost:(NSString *)host) {
    SSDKSnapbug *snapbug = [self snapbugInstance];
    if (snapbug) {
        [snapbug updateServerHostHost:host];
    }
}

RCT_EXPORT_METHOD(getServerAddress:(RCTPromiseResolveBlock)resolve rejecter:(RCTPromiseRejectBlock)reject) {
    SSDKSnapbug *snapbug = [self snapbugInstance];
    resolve(snapbug ? snapbug.serverAddress : [NSNull null]);
}

RCT_EXPORT_METHOD(isInitialized:(RCTPromiseResolveBlock)resolve rejecter:(RCTPromiseRejectBlock)reject) {
    resolve(@([self snapbugInstance] != nil));
}

#pragma mark - Bridge Listeners

- (void)registerBridgeListeners {
    if (_messageListenerRegistered) return;
    SSDKSnapbug *snapbug = [self snapbugInstance];
    if (!snapbug) return;

    __weak typeof(self) weakSelf = self;

    SnapbugMessageListenerWrapper *msgListener = [[SnapbugMessageListenerWrapper alloc] init];
    msgListener.handler = ^(NSString *plugin, NSString *method, NSString *body) {
        __strong typeof(weakSelf) strongSelf = weakSelf;
        if (!strongSelf || !strongSelf->_hasListeners) return;
        [strongSelf sendEventWithName:@"onSnapbugEvent"
                                 body:@{@"type": @"message", @"plugin": plugin, @"method": method, @"body": body}];
    };
    [snapbug addBridgeMessageListenerListener:msgListener];

    SnapbugConnectionListenerWrapper *connListener = [[SnapbugConnectionListenerWrapper alloc] init];
    connListener.handler = ^{
        __strong typeof(weakSelf) strongSelf = weakSelf;
        if (!strongSelf || !strongSelf->_hasListeners) return;
        [strongSelf sendEventWithName:@"onSnapbugEvent" body:@{@"type": @"connected"}];
    };
    [snapbug addBridgeConnectionListenerListener:connListener];

    _messageListenerRegistered = YES;
}

#pragma mark - Helpers

- (SSDKSnapbug *)snapbugInstance {
    return SSDKSnapbugCompanion.shared.instance;
}

@end
