import 'package:flutter/material.dart';

import 'bridge.dart';
import 'home_screen.dart';
import 'theme.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  runApp(J2meApp(bridge: Bridge()));
}

class J2meApp extends StatelessWidget {
  final Bridge bridge;
  const J2meApp({super.key, required this.bridge});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'J2ME Manager',
      debugShowCheckedModeBanner: false,
      theme: AppTheme.build(light: true),
      darkTheme: AppTheme.build(light: false),
      themeMode: ThemeMode.system,
      home: HomeScreen(bridge: bridge),
    );
  }
}
