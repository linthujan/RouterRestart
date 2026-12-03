import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:router_restart/main.dart';

void main() {
  final calls = <String>[];

  void mock(WidgetTester tester, {required bool saved, required bool countdown}) {
    calls.clear();
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(router, (MethodCall call) async {
      calls.add(call.method);
      if (call.method != 'load') return null;
      return {'account': 'useradmin', 'saved': saved, 'restartOnOpen': true, 'countdown': countdown};
    });
  }

  testWidgets('explains itself where there is no Android side', (tester) async {
    tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(router, (call) async => throw MissingPluginException());
    await tester.pumpWidget(const App());
    await tester.pumpAndSettle();
    expect(find.textContaining('Android only'), findsOneWidget);
  });

  testWidgets('first run shows setup and never restarts', (tester) async {
    mock(tester, saved: false, countdown: false);
    await tester.pumpWidget(const App());
    await tester.pumpAndSettle();
    expect(find.text('Test login and save'), findsOneWidget);
    expect(calls, ['load']);
  });

  testWidgets('icon tap restarts after 3 seconds', (tester) async {
    mock(tester, saved: true, countdown: true);
    await tester.pumpWidget(const App());
    await tester.pump();
    await tester.pump(const Duration(seconds: 2));
    expect(calls, isNot(contains('restart')));
    await tester.pump(const Duration(seconds: 1));
    expect(calls.where((c) => c == 'restart'), hasLength(1));
  });

  testWidgets('Cancel stops the countdown', (tester) async {
    mock(tester, saved: true, countdown: true);
    await tester.pumpWidget(const App());
    await tester.pump();
    await tester.tap(find.text('Cancel'));
    await tester.pump(const Duration(seconds: 5));
    expect(calls, isNot(contains('restart')));
  });
}
