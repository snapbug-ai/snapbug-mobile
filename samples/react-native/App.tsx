import React, {useState} from 'react';
import {
  Alert,
  FlatList,
  Image,
  Pressable,
  ScrollView,
  StyleSheet,
  Switch,
  Text,
  View,
} from 'react-native';
import {SafeAreaProvider, SafeAreaView} from 'react-native-safe-area-context';

// NOTE: snapbug-react-native bridge requires native Snapbug SDK to be
// initialized in the host app's Application class via startSnapbug().
// For now the demo works standalone — network/analytics/crash calls
// are sent through the bridge and silently no-op if Snapbug is not init.

import {
  Snapbug,
  patchFetch,
} from 'snapbug-react-native';

// ─── Snapbug Brand Colors ───────────────────────────────────────────

const SnapbugColors = {
  primary: '#006e2f',
  primaryContainer: '#22c55e',
  secondary: '#4b41e1',
  secondaryContainer: '#645efb',
  surface: '#f8f9ff',
  onSurface: '#0d1c2e',
  onSurfaceVariant: '#3d4a3d',
  error: '#ba1a1a',
};

// ─── Init SDK ───────────────────────────────────────────────────────

Snapbug.start();
patchFetch();

// Демо Logs-плагина: на iOS console.* форвардится JS-хуком (os_log мимо stdout),
// на Android то же самое ловится нативным SDK из logcat.
setTimeout(() => {
  console.log('RN sample: Logs plugin demo — console.log after launch');
  console.warn('RN sample: Logs plugin demo — console.warn after launch');
  console.error('RN sample: Logs plugin demo — console.error after launch');
}, 3000);

// ─── Data ───────────────────────────────────────────────────────────

interface Product {
  id: number;
  name: string;
  price: string;
  imageId: number;
  description: string;
}

interface Review {
  id: number;
  author: string;
  rating: number;
  text: string;
}

const products: Product[] = [
  {id: 1, name: 'Wireless Headphones', price: '$79.99', imageId: 10, description: 'Premium noise-cancelling wireless headphones with 30h battery life.'},
  {id: 2, name: 'Smart Watch', price: '$199.99', imageId: 20, description: 'Track your fitness, receive notifications, and monitor your health.'},
  {id: 3, name: 'Portable Speaker', price: '$49.99', imageId: 30, description: 'Waterproof Bluetooth speaker with 360-degree sound.'},
  {id: 4, name: 'USB-C Hub', price: '$34.99', imageId: 40, description: '7-in-1 USB-C hub with HDMI, USB 3.0, SD card reader.'},
  {id: 5, name: 'Mechanical Keyboard', price: '$129.99', imageId: 50, description: 'RGB mechanical keyboard with hot-swappable switches.'},
  {id: 6, name: 'Webcam 4K', price: '$89.99', imageId: 60, description: 'Ultra HD webcam with auto-focus and noise-cancelling mic.'},
  {id: 7, name: 'Phone Stand', price: '$19.99', imageId: 70, description: 'Adjustable aluminum phone/tablet stand. Foldable.'},
  {id: 8, name: 'Power Bank', price: '$39.99', imageId: 80, description: '20000mAh power bank with fast charging.'},
];

const reviewsFor = (_productId: number): Review[] => [
  {id: 1, author: 'Alice', rating: 5, text: 'Absolutely love it! Best purchase this year.'},
  {id: 2, author: 'Bob', rating: 4, text: 'Good product, fast shipping. Minor packaging issue.'},
  {id: 3, author: 'Charlie', rating: 3, text: 'Decent for the price. Works as described.'},
  {id: 4, author: 'Diana', rating: 5, text: 'Exceeded my expectations! Would recommend.'},
  {id: 5, author: 'Eve', rating: 2, text: 'Had some connectivity issues. Support was helpful.'},
  {id: 6, author: 'Frank', rating: 4, text: 'Solid build quality. Using it daily.'},
];

// ─── Helpers ────────────────────────────────────────────────────────

function logAnalytics(event: string, props: Record<string, string> = {}) {
  Snapbug.analytics('firebase').logEvents([{eventName: event, properties: props}]);
}

function Stars({rating, size = 16}: {rating: number; size?: number}) {
  return (
    <View style={{flexDirection: 'row'}}>
      {[0, 1, 2, 3, 4].map(i => (
        <Text key={i} style={{fontSize: size, color: i < rating ? '#FFC107' : '#CCC'}}>
          {i < rating ? '★' : '☆'}
        </Text>
      ))}
    </View>
  );
}

// ─── App ────────────────────────────────────────────────────────────

type Route =
  | {screen: 'ProductList'}
  | {screen: 'ProductDetail'; productId: number}
  | {screen: 'ReviewList'; productId: number}
  | {screen: 'ReviewDetail'; productId: number; reviewId: number}
  | {screen: 'Settings'}
  | {screen: 'About'};

function App() {
  const [route, setRoute] = useState<Route>({screen: 'ProductList'});
  const [toast, setToast] = useState<string | null>(null);

  const navigate = (r: Route) => {
    setRoute(r);
    logAnalytics('screen_view', {screen: r.screen});
  };

  const showToast = (msg: string) => {
    setToast(msg);
    setTimeout(() => setToast(null), 2000);
  };

  const runHttpTest = async () => {
    try {
      const res = await fetch('https://jsonplaceholder.typicode.com/todos/1');
      showToast(`HTTP test: ${res.status}`);
    } catch (e: any) {
      showToast(`HTTP error: ${e.message}`);
    }
  };

  const runPostTest = async () => {
    try {
      const res = await fetch('https://jsonplaceholder.typicode.com/posts', {
        method: 'POST',
        headers: {'Content-Type': 'application/json'},
        body: JSON.stringify({title: 'foo', body: 'bar', userId: 1}),
      });
      showToast(`POST test: ${res.status}`);
    } catch (e: any) {
      showToast(`POST error: ${e.message}`);
    }
  };

  return (
    <SafeAreaProvider>
      <SafeAreaView style={styles.container}>
        {/* Action Buttons */}
        <View style={styles.actionRow}>
          <ActionBtn label="HTTP test" onPress={runHttpTest} />
          <ActionBtn label="POST test" onPress={runPostTest} />
          <ActionBtn
            label="crash"
            onPress={() => {
              throw new Error('my custom crash');
            }}
          />
          <ActionBtn label="dialog" onPress={() => Alert.alert('Test Dialog', 'Testing dialog overlay')} />
          <ActionBtn
            label="analytics"
            onPress={() => {
              logAnalytics('clicked user', {userId: '1024', username: 'florent', index: '3'});
              logAnalytics('opened profile', {userId: '2048', username: 'kevin', age: '34'});
              showToast('Analytics events sent');
            }}
          />
        </View>

        {/* Current Screen */}
        {route.screen === 'ProductList' && (
          <ProductListScreen
            onProductClick={id => navigate({screen: 'ProductDetail', productId: id})}
            onSettingsClick={() => navigate({screen: 'Settings'})}
          />
        )}
        {route.screen === 'ProductDetail' && (
          <ProductDetailScreen
            product={products.find(p => p.id === route.productId)!}
            onBack={() => navigate({screen: 'ProductList'})}
            onReviewsClick={() => navigate({screen: 'ReviewList', productId: route.productId})}
            onToast={showToast}
          />
        )}
        {route.screen === 'ReviewList' && (
          <ReviewListScreen
            reviews={reviewsFor(route.productId)}
            onBack={() => navigate({screen: 'ProductDetail', productId: route.productId})}
            onReviewClick={id => navigate({screen: 'ReviewDetail', productId: route.productId, reviewId: id})}
          />
        )}
        {route.screen === 'ReviewDetail' && (
          <ReviewDetailScreen
            product={products.find(p => p.id === route.productId)!}
            review={reviewsFor(route.productId).find(r => r.id === route.reviewId)!}
            onBack={() => navigate({screen: 'ReviewList', productId: route.productId})}
          />
        )}
        {route.screen === 'Settings' && (
          <SettingsScreen onBack={() => navigate({screen: 'ProductList'})} onAboutClick={() => navigate({screen: 'About'})} />
        )}
        {route.screen === 'About' && <AboutScreen onBack={() => navigate({screen: 'Settings'})} />}

        {/* Toast */}
        {toast && (
          <View style={styles.toast}>
            <Text style={styles.toastText}>{toast}</Text>
          </View>
        )}
      </SafeAreaView>
    </SafeAreaProvider>
  );
}

// ─── Screens ────────────────────────────────────────────────────────

function ProductListScreen({onProductClick, onSettingsClick}: {onProductClick: (id: number) => void; onSettingsClick: () => void}) {
  return (
    <View style={{flex: 1}}>
      <View style={styles.header}>
        <Text style={styles.headerTitle}>Products</Text>
        <Pressable onPress={onSettingsClick}>
          <Text style={{fontSize: 24}}>⚙️</Text>
        </Pressable>
      </View>
      <FlatList
        data={products}
        keyExtractor={p => String(p.id)}
        contentContainerStyle={{padding: 16}}
        renderItem={({item: p}) => (
          <Pressable style={styles.card} onPress={() => onProductClick(p.id)}>
            <Image source={{uri: `https://picsum.photos/id/${p.imageId}/200/200`}} style={styles.productImage} />
            <View style={{flex: 1}}>
              <Text style={styles.productName}>{p.name}</Text>
              <Text style={styles.productPrice}>{p.price}</Text>
            </View>
          </Pressable>
        )}
      />
    </View>
  );
}

function ProductDetailScreen({
  product,
  onBack,
  onReviewsClick,
  onToast,
}: {
  product: Product;
  onBack: () => void;
  onReviewsClick: () => void;
  onToast: (msg: string) => void;
}) {
  return (
    <ScrollView>
      <BackHeader title={product.name} onBack={onBack} />
      <Image source={{uri: `https://picsum.photos/id/${product.imageId}/800/400`}} style={{height: 200, width: '100%'}} />
      <View style={{padding: 16}}>
        <Text style={[styles.productPrice, {fontSize: 22, marginBottom: 8}]}>{product.price}</Text>
        <Text style={{marginBottom: 16}}>{product.description}</Text>
        <View style={{flexDirection: 'row', gap: 8, marginBottom: 12}}>
          <Pressable
            style={[styles.btn, styles.btnFilled]}
            onPress={() => {
              logAnalytics('add_to_cart', {product_id: `${product.id}`, product: product.name, price: product.price});
              onToast(`${product.name} added to cart`);
            }}>
            <Text style={styles.btnFilledText}>Add to Cart</Text>
          </Pressable>
          <Pressable
            style={[styles.btn, styles.btnOutlined]}
            onPress={() => logAnalytics('buy_now', {product_id: `${product.id}`, product: product.name, price: product.price})}>
            <Text style={styles.btnOutlinedText}>Buy Now</Text>
          </Pressable>
        </View>
        <Pressable style={[styles.btn, styles.btnFilled, {width: '100%'}]} onPress={onReviewsClick}>
          <Text style={styles.btnFilledText}>★ Reviews ({reviewsFor(product.id).length})</Text>
        </Pressable>
      </View>
    </ScrollView>
  );
}

function ReviewListScreen({reviews, onBack, onReviewClick}: {reviews: Review[]; onBack: () => void; onReviewClick: (id: number) => void}) {
  return (
    <View style={{flex: 1}}>
      <BackHeader title="Reviews" onBack={onBack} />
      <FlatList
        data={reviews}
        keyExtractor={r => String(r.id)}
        contentContainerStyle={{padding: 16}}
        renderItem={({item: r}) => (
          <Pressable style={styles.card} onPress={() => onReviewClick(r.id)}>
            <View style={{flex: 1}}>
              <View style={{flexDirection: 'row', justifyContent: 'space-between', marginBottom: 4}}>
                <Text style={{fontWeight: '600'}}>{r.author}</Text>
                <Stars rating={r.rating} />
              </View>
              <Text numberOfLines={2} style={{color: '#666'}}>
                {r.text}
              </Text>
            </View>
          </Pressable>
        )}
      />
    </View>
  );
}

function ReviewDetailScreen({product, review, onBack}: {product: Product; review: Review; onBack: () => void}) {
  return (
    <ScrollView>
      <BackHeader title={`Review by ${review.author}`} onBack={onBack} />
      <View style={{padding: 16}}>
        <Text style={{color: '#888', marginBottom: 8}}>Product: {product.name}</Text>
        <Stars rating={review.rating} size={24} />
        <Text style={{marginTop: 12, marginBottom: 24}}>{review.text}</Text>
        <Text style={{fontWeight: '500', marginBottom: 8}}>Was this review helpful?</Text>
        <View style={{flexDirection: 'row', gap: 8}}>
          <Pressable style={[styles.btn, styles.btnOutlined]} onPress={() => logAnalytics('review_helpful', {review_id: `${review.id}`, helpful: 'yes'})}>
            <Text style={styles.btnOutlinedText}>Yes</Text>
          </Pressable>
          <Pressable style={[styles.btn, styles.btnOutlined]} onPress={() => logAnalytics('review_helpful', {review_id: `${review.id}`, helpful: 'no'})}>
            <Text style={styles.btnOutlinedText}>No</Text>
          </Pressable>
          <Pressable onPress={() => logAnalytics('review_report', {review_id: `${review.id}`})}>
            <Text style={{color: SnapbugColors.secondary, padding: 8}}>Report</Text>
          </Pressable>
        </View>
      </View>
    </ScrollView>
  );
}

function SettingsScreen({onBack, onAboutClick}: {onBack: () => void; onAboutClick: () => void}) {
  const [notifications, setNotifications] = useState(true);
  const [darkMode, setDarkMode] = useState(false);
  const [analytics, setAnalytics] = useState(true);

  const toggle = (key: string, value: boolean) => logAnalytics('setting_changed', {setting: key, value: `${value}`});

  return (
    <ScrollView>
      <BackHeader title="Settings" onBack={onBack} />
      <View style={{padding: 16}}>
        <SettingRow
          label="Push Notifications"
          value={notifications}
          onChange={v => {
            setNotifications(v);
            toggle('notifications', v);
          }}
        />
        <SettingRow
          label="Dark Mode"
          value={darkMode}
          onChange={v => {
            setDarkMode(v);
            toggle('dark_mode', v);
          }}
        />
        <SettingRow
          label="Analytics"
          value={analytics}
          onChange={v => {
            setAnalytics(v);
            toggle('analytics', v);
          }}
        />

        <View style={{marginTop: 16, gap: 8}}>
          {['Clear Cache', 'Export Data'].map(label => (
            <Pressable
              key={label}
              style={[styles.btn, styles.btnFilled, {width: '100%'}]}
              onPress={() => logAnalytics('button_tap', {button: label.toLowerCase().replace(' ', '_')})}>
              <Text style={styles.btnFilledText}>{label}</Text>
            </Pressable>
          ))}
          <Pressable style={[styles.btn, styles.btnOutlined, {width: '100%'}]} onPress={onAboutClick}>
            <Text style={styles.btnOutlinedText}>About</Text>
          </Pressable>
        </View>

        <Pressable style={{marginTop: 16, alignItems: 'center'}} onPress={() => logAnalytics('button_tap', {button: 'log_out'})}>
          <Text style={{color: 'red'}}>Log Out</Text>
        </Pressable>
      </View>
    </ScrollView>
  );
}

function AboutScreen({onBack}: {onBack: () => void}) {
  return (
    <View style={{flex: 1}}>
      <BackHeader title="About" onBack={onBack} />
      <View style={{flex: 1, alignItems: 'center', justifyContent: 'center', padding: 16}}>
        <Text style={{fontSize: 28, fontWeight: 'bold'}}>Snapbug Sample</Text>
        <Text style={{marginTop: 4}}>Version 1.0.0</Text>
        <Text style={{marginTop: 12, textAlign: 'center'}}>A sample app to demonstrate Snapbug SDK capabilities.</Text>
        <Text style={{color: '#888', marginTop: 4}}>Built with React Native</Text>
        <View style={{marginTop: 24, gap: 8}}>
          {['Privacy Policy', 'Terms of Service', 'Open Source Licenses'].map(label => (
            <Pressable
              key={label}
              style={[styles.btn, styles.btnOutlined]}
              onPress={() => logAnalytics('button_tap', {button: label.toLowerCase().replace(/ /g, '_')})}>
              <Text style={styles.btnOutlinedText}>{label}</Text>
            </Pressable>
          ))}
        </View>
      </View>
    </View>
  );
}

// ─── Shared Components ──────────────────────────────────────────────

function BackHeader({title, onBack}: {title: string; onBack: () => void}) {
  return (
    <View style={{flexDirection: 'row', alignItems: 'center', padding: 8}}>
      <Pressable onPress={onBack} style={{padding: 8}}>
        <Text style={{fontSize: 20}}>←</Text>
      </Pressable>
      <Text style={{fontSize: 20, fontWeight: 'bold', flex: 1}} numberOfLines={1}>
        {title}
      </Text>
    </View>
  );
}

function ActionBtn({label, onPress}: {label: string; onPress: () => void}) {
  return (
    <Pressable style={[styles.btn, styles.btnFilled]} onPress={onPress}>
      <Text style={styles.btnFilledText}>{label}</Text>
    </Pressable>
  );
}

function SettingRow({label, value, onChange}: {label: string; value: boolean; onChange: (v: boolean) => void}) {
  return (
    <View style={{flexDirection: 'row', justifyContent: 'space-between', alignItems: 'center', paddingVertical: 8}}>
      <Text>{label}</Text>
      <Switch value={value} onValueChange={onChange} />
    </View>
  );
}

// ─── Styles ─────────────────────────────────────────────────────────

const styles = StyleSheet.create({
  container: {flex: 1, backgroundColor: SnapbugColors.surface},
  actionRow: {flexDirection: 'row', flexWrap: 'wrap', gap: 6, padding: 8},
  header: {flexDirection: 'row', alignItems: 'center', justifyContent: 'space-between', padding: 16},
  headerTitle: {fontSize: 28, fontWeight: 'bold', color: SnapbugColors.onSurface},
  card: {
    flexDirection: 'row',
    backgroundColor: '#FFF',
    borderRadius: 12,
    padding: 12,
    marginBottom: 8,
    shadowColor: '#000',
    shadowOpacity: 0.05,
    shadowRadius: 2,
    shadowOffset: {width: 0, height: 1},
    elevation: 1,
    gap: 12,
  },
  productImage: {width: 60, height: 60, borderRadius: 8, backgroundColor: '#E0E0E0'},
  productName: {fontWeight: '600', fontSize: 16, color: SnapbugColors.onSurface},
  productPrice: {color: SnapbugColors.primary, fontWeight: '600'},
  btn: {paddingHorizontal: 16, paddingVertical: 10, borderRadius: 20, alignItems: 'center'},
  btnFilled: {backgroundColor: SnapbugColors.primary},
  btnFilledText: {color: '#FFF', fontWeight: '600', fontSize: 13},
  btnOutlined: {borderWidth: 1, borderColor: SnapbugColors.primary},
  btnOutlinedText: {color: SnapbugColors.primary, fontWeight: '600', fontSize: 13},
  toast: {
    position: 'absolute',
    bottom: 24,
    left: 24,
    right: 24,
    backgroundColor: 'rgba(0,0,0,0.8)',
    borderRadius: 20,
    padding: 12,
    alignItems: 'center',
  },
  toastText: {color: '#FFF', fontSize: 14},
});

export default App;
