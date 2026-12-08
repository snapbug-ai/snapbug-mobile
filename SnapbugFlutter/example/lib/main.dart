import 'dart:async';

import 'package:dio/dio.dart';
import 'package:flutter/material.dart';
import 'package:shared_preferences/shared_preferences.dart';
import 'package:snapbug_flutter/snapbug_flutter.dart';

import 'demo_feed.dart';

void main() {
  runZonedGuarded(() async {
    WidgetsFlutterBinding.ensureInitialized();

    await Snapbug.start();

    final prefs = await SharedPreferences.getInstance();
    if (prefs.getBool(DemoFeed.prefsKey) ?? true) {
      DemoFeed.instance.start();
    }

    // Демо Logs-плагина: Android ловит через logcat, iOS — через
    // Dart-форвардинг (debugPrint-хук + zoneSpecification ниже для print).
    Timer(const Duration(seconds: 3), () {
      print('Flutter sample: Logs plugin demo — print() after launch');
      debugPrint('Flutter sample: Logs plugin demo — debugPrint() after launch');
    });

    runApp(const SnapbugSampleApp());
  }, (error, stack) {
    SnapbugCrashReporter.reportError(error, stack);
  }, zoneSpecification: SnapbugLogs.zoneSpecification());
}

// --- Data ---

class Product {
  final int id;
  final String name;
  final String price;
  final int imageId;
  final String description;
  const Product(this.id, this.name, this.price, this.imageId, this.description);
}

class Review {
  final int id;
  final String author;
  final int rating;
  final String text;
  const Review(this.id, this.author, this.rating, this.text);
}

const products = [
  Product(1, 'Wireless Headphones', '\$79.99', 10,
      'Premium noise-cancelling wireless headphones with 30h battery life.'),
  Product(2, 'Smart Watch', '\$199.99', 20,
      'Track your fitness, receive notifications, and monitor your health.'),
  Product(3, 'Portable Speaker', '\$49.99', 30,
      'Waterproof Bluetooth speaker with 360-degree sound.'),
  Product(4, 'USB-C Hub', '\$34.99', 40,
      '7-in-1 USB-C hub with HDMI, USB 3.0, SD card reader.'),
  Product(5, 'Mechanical Keyboard', '\$129.99', 50,
      'RGB mechanical keyboard with hot-swappable switches.'),
  Product(6, 'Webcam 4K', '\$89.99', 60,
      'Ultra HD webcam with auto-focus and noise-cancelling mic.'),
  Product(7, 'Phone Stand', '\$19.99', 70,
      'Adjustable aluminum phone/tablet stand. Foldable.'),
  Product(8, 'Power Bank', '\$39.99', 80,
      '20000mAh power bank with fast charging.'),
];

List<Review> reviewsFor(int productId) => const [
      Review(1, 'Alice', 5, 'Absolutely love it! Best purchase this year.'),
      Review(2, 'Bob', 4, 'Good product, fast shipping. Minor packaging issue.'),
      Review(3, 'Charlie', 3, 'Decent for the price. Works as described.'),
      Review(4, 'Diana', 5, 'Exceeded my expectations! Would recommend.'),
      Review(5, 'Eve', 2, 'Had some connectivity issues. Support was helpful.'),
      Review(6, 'Frank', 4, 'Solid build quality. Using it daily.'),
    ];

// --- App ---

class SnapbugSampleApp extends StatelessWidget {
  const SnapbugSampleApp({super.key});

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'Snapbug Flutter Sample',
      theme: ThemeData(
        useMaterial3: true,
        colorScheme: ColorScheme.fromSeed(
          seedColor: const Color(0xFF006E2F),
          primary: const Color(0xFF006E2F),
          secondary: const Color(0xFF4B41E1),
          tertiary: const Color(0xFF732EE4),
          surface: const Color(0xFFF8F9FF),
          error: const Color(0xFFBA1A1A),
        ),
      ),
      home: const SampleHome(),
    );
  }
}

class SampleHome extends StatefulWidget {
  const SampleHome({super.key});
  @override
  State<SampleHome> createState() => _SampleHomeState();
}

class _SampleHomeState extends State<SampleHome> {
  final _dio = Dio()..interceptors.add(SnapbugDioInterceptor());

  Widget _currentScreen = const SizedBox();

  @override
  void initState() {
    super.initState();
    _navigate('ProductList');
  }

  void _navigate(String screen, {int? productId, int? reviewId}) {
    setState(() {
      switch (screen) {
        case 'ProductList':
          _currentScreen = _ProductListScreen(
            onProductClick: (id) => _navigate('ProductDetail', productId: id),
            onSettingsClick: () => _navigate('Settings'),
          );
        case 'ProductDetail':
          _currentScreen = _ProductDetailScreen(
            product: products.firstWhere((p) => p.id == productId),
            onBack: () => _navigate('ProductList'),
            onReviewsClick: () =>
                _navigate('ReviewList', productId: productId),
            onToast: _showToast,
          );
        case 'ReviewList':
          _currentScreen = _ReviewListScreen(
            reviews: reviewsFor(productId!),
            onBack: () => _navigate('ProductDetail', productId: productId),
            onReviewClick: (id) => _navigate('ReviewDetail',
                productId: productId, reviewId: id),
          );
        case 'ReviewDetail':
          _currentScreen = _ReviewDetailScreen(
            product: products.firstWhere((p) => p.id == productId),
            review: reviewsFor(productId!).firstWhere((r) => r.id == reviewId),
            onBack: () => _navigate('ReviewList', productId: productId),
          );
        case 'Settings':
          _currentScreen = _SettingsScreen(
            onBack: () => _navigate('ProductList'),
            onAboutClick: () => _navigate('About'),
          );
        case 'About':
          _currentScreen = _AboutScreen(
            onBack: () => _navigate('Settings'),
          );
      }
    });
    _logAnalytics('screen_view', {'screen': screen});
  }

  void _showToast(String message) {
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(message), duration: const Duration(seconds: 2)));
  }

  void _logAnalytics(String event, [Map<String, String> props = const {}]) {
    Snapbug.analytics('firebase').logEvents([AnalyticsEvent(event, properties: props)]);
  }

  @override
  Widget build(BuildContext context) {
    return Scaffold(
      body: SafeArea(
        child: Column(
          children: [
            // Action buttons
            Padding(
              padding: const EdgeInsets.all(8),
              child: Wrap(
                spacing: 6,
                runSpacing: 6,
                children: [
                  _ActionButton('HTTP test', () async {
                    try {
                      final r = await _dio.get('https://jsonplaceholder.typicode.com/todos/1');
                      _showToast('HTTP test: ${r.statusCode}');
                    } catch (e) {
                      _showToast('HTTP error: $e');
                    }
                  }),
                  _ActionButton('POST test', () async {
                    try {
                      final r = await _dio.post(
                        'https://jsonplaceholder.typicode.com/posts',
                        data: {'title': 'foo', 'body': 'bar', 'userId': 1},
                      );
                      _showToast('POST test: ${r.statusCode}');
                    } catch (e) {
                      _showToast('POST error: $e');
                    }
                  }),
                  _ActionButton('crash', () => throw Exception('my custom crash')),
                  _ActionButton('show dialog', () {
                    showDialog(
                      context: context,
                      builder: (_) => AlertDialog(
                        title: const Text('Test Dialog'),
                        content: const Text('Testing dialog overlay'),
                        actions: [TextButton(onPressed: () => Navigator.pop(context), child: const Text('OK'))],
                      ),
                    );
                  }),
                  _ActionButton('analytics', () {
                    _logAnalytics('clicked user', {'userId': '1024', 'username': 'florent', 'index': '3'});
                    _logAnalytics('opened profile', {'userId': '2048', 'username': 'kevin', 'age': '34'});
                    _showToast('Analytics events sent');
                  }),
                  _DemoModeSwitch(),
                ],
              ),
            ),
            Expanded(child: _currentScreen),
          ],
        ),
      ),
    );
  }
}

// --- Screens ---

class _ProductListScreen extends StatelessWidget {
  final void Function(int) onProductClick;
  final VoidCallback onSettingsClick;
  const _ProductListScreen({required this.onProductClick, required this.onSettingsClick});

  @override
  Widget build(BuildContext context) {
    return Column(
      children: [
        Padding(
          padding: const EdgeInsets.symmetric(horizontal: 16),
          child: Row(
            children: [
              Text('Products', style: Theme.of(context).textTheme.headlineMedium?.copyWith(fontWeight: FontWeight.bold)),
              const Spacer(),
              IconButton(icon: const Icon(Icons.settings), onPressed: onSettingsClick),
            ],
          ),
        ),
        Expanded(
          child: ListView.builder(
            padding: const EdgeInsets.all(16),
            itemCount: products.length,
            itemBuilder: (_, i) {
              final p = products[i];
              return Card(
                margin: const EdgeInsets.only(bottom: 8),
                child: ListTile(
                  leading: ClipRRect(
                    borderRadius: BorderRadius.circular(8),
                    child: Image.network(
                      'https://picsum.photos/id/${p.imageId}/200/200',
                      width: 60, height: 60, fit: BoxFit.cover,
                      errorBuilder: (_, __, ___) => Container(width: 60, height: 60, color: Colors.grey[300]),
                    ),
                  ),
                  title: Text(p.name, style: const TextStyle(fontWeight: FontWeight.w600)),
                  subtitle: Text(p.price, style: TextStyle(color: Theme.of(context).colorScheme.primary)),
                  onTap: () => onProductClick(p.id),
                ),
              );
            },
          ),
        ),
      ],
    );
  }
}

class _ProductDetailScreen extends StatelessWidget {
  final Product product;
  final VoidCallback onBack;
  final VoidCallback onReviewsClick;
  final void Function(String) onToast;
  const _ProductDetailScreen({
    required this.product, required this.onBack,
    required this.onReviewsClick, required this.onToast,
  });

  @override
  Widget build(BuildContext context) {
    return SingleChildScrollView(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          _BackHeader(title: product.name, onBack: onBack),
          Image.network(
            'https://picsum.photos/id/${product.imageId}/800/400',
            height: 200, width: double.infinity, fit: BoxFit.cover,
            errorBuilder: (_, __, ___) => Container(height: 200, color: Colors.grey[300]),
          ),
          Padding(
            padding: const EdgeInsets.all(16),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(product.price,
                    style: Theme.of(context).textTheme.titleLarge?.copyWith(
                        fontWeight: FontWeight.bold,
                        color: Theme.of(context).colorScheme.primary)),
                const SizedBox(height: 8),
                Text(product.description),
                const SizedBox(height: 16),
                Row(children: [
                  FilledButton(
                    onPressed: () {
                      Snapbug.analytics('firebase').logEvents([
                        AnalyticsEvent('add_to_cart', properties: {
                          'product_id': '${product.id}', 'product': product.name, 'price': product.price,
                        }),
                      ]);
                      onToast('${product.name} added to cart');
                    },
                    child: const Text('Add to Cart'),
                  ),
                  const SizedBox(width: 8),
                  OutlinedButton(
                    onPressed: () {
                      Snapbug.analytics('firebase').logEvents([
                        AnalyticsEvent('buy_now', properties: {
                          'product_id': '${product.id}', 'product': product.name, 'price': product.price,
                        }),
                      ]);
                    },
                    child: const Text('Buy Now'),
                  ),
                ]),
                const SizedBox(height: 12),
                SizedBox(
                  width: double.infinity,
                  child: FilledButton.icon(
                    icon: const Icon(Icons.star),
                    label: Text('Reviews (${reviewsFor(product.id).length})'),
                    onPressed: onReviewsClick,
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _ReviewListScreen extends StatelessWidget {
  final List<Review> reviews;
  final VoidCallback onBack;
  final void Function(int) onReviewClick;
  const _ReviewListScreen({required this.reviews, required this.onBack, required this.onReviewClick});

  @override
  Widget build(BuildContext context) {
    return Column(
      children: [
        _BackHeader(title: 'Reviews', onBack: onBack),
        Expanded(
          child: ListView.builder(
            padding: const EdgeInsets.all(16),
            itemCount: reviews.length,
            itemBuilder: (_, i) {
              final r = reviews[i];
              return Card(
                margin: const EdgeInsets.only(bottom: 8),
                child: ListTile(
                  title: Row(children: [
                    Text(r.author, style: const TextStyle(fontWeight: FontWeight.w600)),
                    const Spacer(),
                    _StarsRow(rating: r.rating, size: 16),
                  ]),
                  subtitle: Text(r.text, maxLines: 2, overflow: TextOverflow.ellipsis),
                  onTap: () => onReviewClick(r.id),
                ),
              );
            },
          ),
        ),
      ],
    );
  }
}

class _ReviewDetailScreen extends StatelessWidget {
  final Product product;
  final Review review;
  final VoidCallback onBack;
  const _ReviewDetailScreen({required this.product, required this.review, required this.onBack});

  @override
  Widget build(BuildContext context) {
    return SingleChildScrollView(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          _BackHeader(title: 'Review by ${review.author}', onBack: onBack),
          Padding(
            padding: const EdgeInsets.all(16),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text('Product: ${product.name}', style: TextStyle(color: Colors.grey[600])),
                const SizedBox(height: 8),
                _StarsRow(rating: review.rating, size: 24),
                const SizedBox(height: 12),
                Text(review.text),
                const SizedBox(height: 24),
                const Text('Was this review helpful?', style: TextStyle(fontWeight: FontWeight.w500)),
                const SizedBox(height: 8),
                Row(children: [
                  OutlinedButton(
                    onPressed: () => Snapbug.analytics('firebase').logEvents([
                      AnalyticsEvent('review_helpful', properties: {'review_id': '${review.id}', 'helpful': 'yes'}),
                    ]),
                    child: const Text('Yes'),
                  ),
                  const SizedBox(width: 8),
                  OutlinedButton(
                    onPressed: () => Snapbug.analytics('firebase').logEvents([
                      AnalyticsEvent('review_helpful', properties: {'review_id': '${review.id}', 'helpful': 'no'}),
                    ]),
                    child: const Text('No'),
                  ),
                  const SizedBox(width: 8),
                  TextButton(
                    onPressed: () => Snapbug.analytics('firebase').logEvents([
                      AnalyticsEvent('review_report', properties: {'review_id': '${review.id}'}),
                    ]),
                    child: const Text('Report'),
                  ),
                ]),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _SettingsScreen extends StatefulWidget {
  final VoidCallback onBack;
  final VoidCallback onAboutClick;
  const _SettingsScreen({required this.onBack, required this.onAboutClick});

  @override
  State<_SettingsScreen> createState() => _SettingsScreenState();
}

class _SettingsScreenState extends State<_SettingsScreen> {
  bool _notifications = true;
  bool _darkMode = false;
  bool _analytics = true;

  void _onToggle(String key, bool value) {
    Snapbug.analytics('firebase').logEvents([
      AnalyticsEvent('setting_changed', properties: {'setting': key, 'value': '$value'}),
    ]);
  }

  @override
  Widget build(BuildContext context) {
    return SingleChildScrollView(
      child: Column(
        children: [
          _BackHeader(title: 'Settings', onBack: widget.onBack),
          SwitchListTile(
            title: const Text('Push Notifications'),
            value: _notifications,
            onChanged: (v) { setState(() => _notifications = v); _onToggle('notifications', v); },
          ),
          SwitchListTile(
            title: const Text('Dark Mode'),
            value: _darkMode,
            onChanged: (v) { setState(() => _darkMode = v); _onToggle('dark_mode', v); },
          ),
          SwitchListTile(
            title: const Text('Analytics'),
            value: _analytics,
            onChanged: (v) { setState(() => _analytics = v); _onToggle('analytics', v); },
          ),
          const SizedBox(height: 16),
          ...[
            ('Clear Cache', 'clear_cache'),
            ('Export Data', 'export_data'),
          ].map((e) => Padding(
                padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 4),
                child: SizedBox(
                  width: double.infinity,
                  child: FilledButton(
                    onPressed: () => Snapbug.analytics('firebase').logEvents([
                      AnalyticsEvent('button_tap', properties: {'button': e.$2}),
                    ]),
                    child: Text(e.$1),
                  ),
                ),
              )),
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 4),
            child: SizedBox(
              width: double.infinity,
              child: OutlinedButton(onPressed: widget.onAboutClick, child: const Text('About')),
            ),
          ),
          const SizedBox(height: 16),
          TextButton(
            onPressed: () => Snapbug.analytics('firebase').logEvents([
              const AnalyticsEvent('button_tap', properties: {'button': 'log_out'}),
            ]),
            child: const Text('Log Out', style: TextStyle(color: Colors.red)),
          ),
        ],
      ),
    );
  }
}

class _AboutScreen extends StatelessWidget {
  final VoidCallback onBack;
  const _AboutScreen({required this.onBack});

  @override
  Widget build(BuildContext context) {
    return Column(
      children: [
        _BackHeader(title: 'About', onBack: onBack),
        const Spacer(),
        Text('Snapbug Sample', style: Theme.of(context).textTheme.headlineLarge?.copyWith(fontWeight: FontWeight.bold)),
        const SizedBox(height: 4),
        const Text('Version 1.0.0'),
        const SizedBox(height: 12),
        const Text('A sample app to demonstrate Snapbug SDK capabilities.', textAlign: TextAlign.center),
        const Text('Built with Flutter', style: TextStyle(color: Colors.grey)),
        const SizedBox(height: 24),
        ...['Privacy Policy', 'Terms of Service', 'Open Source Licenses'].map(
          (label) => Padding(
            padding: const EdgeInsets.symmetric(vertical: 4),
            child: OutlinedButton(
              onPressed: () => Snapbug.analytics('firebase').logEvents([
                AnalyticsEvent('button_tap', properties: {'button': label.toLowerCase().replaceAll(' ', '_')}),
              ]),
              child: Text(label),
            ),
          ),
        ),
        const Spacer(),
      ],
    );
  }
}

// --- Shared Widgets ---

class _BackHeader extends StatelessWidget {
  final String title;
  final VoidCallback onBack;
  const _BackHeader({required this.title, required this.onBack});

  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 4),
      child: Row(children: [
        IconButton(icon: const Icon(Icons.arrow_back), onPressed: onBack),
        Expanded(
          child: Text(title,
              style: Theme.of(context).textTheme.titleLarge?.copyWith(fontWeight: FontWeight.bold),
              overflow: TextOverflow.ellipsis),
        ),
      ]),
    );
  }
}

class _StarsRow extends StatelessWidget {
  final int rating;
  final double size;
  const _StarsRow({required this.rating, required this.size});

  @override
  Widget build(BuildContext context) {
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: List.generate(5, (i) => Icon(
        i < rating ? Icons.star : Icons.star_border,
        color: i < rating ? Colors.amber : Colors.grey,
        size: size,
      )),
    );
  }
}

class _DemoModeSwitch extends StatefulWidget {
  @override
  State<_DemoModeSwitch> createState() => _DemoModeSwitchState();
}

class _DemoModeSwitchState extends State<_DemoModeSwitch> {
  bool _enabled = DemoFeed.instance.isRunning;

  Future<void> _toggle(bool value) async {
    setState(() => _enabled = value);
    final prefs = await SharedPreferences.getInstance();
    await prefs.setBool(DemoFeed.prefsKey, value);
    if (value) {
      DemoFeed.instance.start();
    } else {
      DemoFeed.instance.stop();
    }
  }

  @override
  Widget build(BuildContext context) {
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        const Text('Demo mode', style: TextStyle(fontSize: 13, fontWeight: FontWeight.w500)),
        Switch(value: _enabled, onChanged: _toggle),
      ],
    );
  }
}

class _ActionButton extends StatelessWidget {
  final String label;
  final VoidCallback onTap;
  const _ActionButton(this.label, this.onTap);

  @override
  Widget build(BuildContext context) {
    return FilledButton(
      onPressed: onTap,
      style: FilledButton.styleFrom(
        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
        textStyle: const TextStyle(fontSize: 13),
      ),
      child: Text(label),
    );
  }
}
