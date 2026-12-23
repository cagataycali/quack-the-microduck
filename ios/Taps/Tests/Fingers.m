#import "Fingers.h"
#import <objc/runtime.h>

@interface XCPointerEventPath : NSObject
- (instancetype)initForTouchAtPoint:(CGPoint)point offset:(double)offset;
- (void)moveToPoint:(CGPoint)point atOffset:(double)offset;
- (void)liftUpAtOffset:(double)offset;
@end
@interface XCSynthesizedEventRecord : NSObject
- (instancetype)initWithName:(NSString *)name interfaceOrientation:(UIInterfaceOrientation)orientation;
- (instancetype)initWithName:(NSString *)name displayID:(long long)display interfaceOrientation:(UIInterfaceOrientation)orientation;
- (void)addPointerEventPath:(XCPointerEventPath *)path;
@end
@protocol QuackEventSynthesizing <NSObject>
- (void)synthesizeEvent:(XCSynthesizedEventRecord *)event completion:(void (^)(BOOL, NSError *_Nullable))completion;
@end

@implementation Finger
@end

@implementation Fingers
+ (void)play:(NSArray<Finger *> *)fingers orientation:(UIInterfaceOrientation)orientation done:(void (^)(NSError *_Nullable))done { [self play:fingers orientation:orientation display:0 done:done]; }
+ (void)play:(NSArray<Finger *> *)fingers orientation:(UIInterfaceOrientation)orientation display:(NSInteger)display done:(void (^)(NSError *_Nullable))done {
    XCSynthesizedEventRecord *event = [NSClassFromString(@"XCSynthesizedEventRecord") alloc];
    event = display ? [event initWithName:@"fingers" displayID:display interfaceOrientation:orientation] : [event initWithName:@"fingers" interfaceOrientation:orientation];
    for (Finger *finger in fingers) {
        XCPointerEventPath *path = [[NSClassFromString(@"XCPointerEventPath") alloc] initForTouchAtPoint:finger.points[0].CGPointValue offset:finger.times[0].doubleValue];
        for (NSUInteger i = 1; i < finger.points.count; i++) [path moveToPoint:finger.points[i].CGPointValue atOffset:finger.times[i].doubleValue];
        [path liftUpAtOffset:finger.times.lastObject.doubleValue + 0.02];
        [event addPointerEventPath:path];
    }
    id<QuackEventSynthesizing> hand = [XCUIDevice.sharedDevice valueForKey:@"eventSynthesizer"];
    [hand synthesizeEvent:event completion:^(BOOL ok, NSError *error) { done(ok ? nil : error ?: [NSError errorWithDomain:@"fingers" code:1 userInfo:nil]); }];
}
+ (void)dontWaitForStillness {
    static dispatch_once_t once;
    dispatch_once(&once, ^{
        Method wait = class_getInstanceMethod(NSClassFromString(@"XCUIApplicationProcess"), NSSelectorFromString(@"waitForQuiescenceIncludingAnimationsIdle:isPreEvent:"));
        if (wait) method_setImplementation(wait, imp_implementationWithBlock(^(id me, BOOL animations, BOOL before) {}));
    });
}
@end
