#import <XCTest/XCTest.h>

NS_ASSUME_NONNULL_BEGIN
/// Several fingers at once, each with its own way over the screen, while the test goes on. XCTest itself offers only
/// one finger that blocks the test until it is lifted, so this uses the parts XCTest is made of. Never part of the app.
@interface Finger : NSObject
/// Points of the screen, held upright, and the seconds at which the finger is there. The first touches, the last lifts.
@property (nonatomic, copy) NSArray<NSValue *> *points;
@property (nonatomic, copy) NSArray<NSNumber *> *times;
@end

@interface Fingers : NSObject
+ (void)play:(NSArray<Finger *> *)fingers orientation:(UIInterfaceOrientation)orientation done:(void (^)(NSError *_Nullable))done;
/// On another display than the first: the inside of iPhone Duo is number 3.
+ (void)play:(NSArray<Finger *> *)fingers orientation:(UIInterfaceOrientation)orientation display:(NSInteger)display done:(void (^)(NSError *_Nullable))done;
/// XCTest waits after every step until nothing on the screen moves. Ducks always move, so that costs seconds each time.
+ (void)dontWaitForStillness;
@end
NS_ASSUME_NONNULL_END
