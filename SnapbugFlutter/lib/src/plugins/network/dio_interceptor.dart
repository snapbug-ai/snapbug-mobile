import 'dart:convert';
import 'dart:typed_data';

import 'package:dio/dio.dart';

import '../../snapbug.dart';
import 'snapbug_network.dart';

/// Dio interceptor that automatically logs all HTTP requests and responses
/// to the Snapbug inspector.
///
/// Usage:
/// ```dart
/// final dio = Dio();
/// dio.interceptors.add(SnapbugDioInterceptor());
/// ```
class SnapbugDioInterceptor extends Interceptor {
  /// Whether to log request/response bodies.
  final bool logBody;

  /// Optional predicate to detect image responses (for preview in the inspector).
  final bool Function(String url)? isImage;

  /// Maximum body size to log (in characters). Bodies larger than this
  /// will be truncated.
  final int maxBodySize;

  SnapbugDioInterceptor({
    this.logBody = true,
    this.isImage,
    this.maxBodySize = 512 * 1024,
  });

  SnapbugNetwork? get _plugin => Snapbug.getPlugin<SnapbugNetwork>();

  @override
  void onRequest(RequestOptions options, RequestInterceptorHandler handler) {
    final plugin = _plugin;
    if (plugin != null) {
      final callId = plugin.generateCallId();
      options.extra['snapbugCallId'] = callId;
      options.extra['snapbugStartTime'] = DateTime.now().millisecondsSinceEpoch;

      String? body;
      if (logBody && options.data != null) {
        body = _bodyToString(options.data);
      }

      plugin.logRequest(
        callId: callId,
        url: options.uri.toString(),
        method: options.method,
        headers: options.headers.map((k, v) => MapEntry(k, v.toString())),
        body: body,
        size: body?.length,
      );
    }

    handler.next(options);
  }

  @override
  void onResponse(Response response, ResponseInterceptorHandler handler) {
    _logResponse(response.requestOptions, response: response);
    handler.next(response);
  }

  @override
  void onError(DioException err, ErrorInterceptorHandler handler) {
    _logResponse(err.requestOptions, response: err.response, error: err);
    handler.next(err);
  }

  void _logResponse(
    RequestOptions options, {
    Response? response,
    DioException? error,
  }) {
    final plugin = _plugin;
    if (plugin == null) return;

    final callId = options.extra['snapbugCallId'] as String?;
    final startTime = options.extra['snapbugStartTime'] as int?;
    if (callId == null || startTime == null) return;

    final durationMs =
        (DateTime.now().millisecondsSinceEpoch - startTime).toDouble();

    final contentType =
        response?.headers.value('content-type');
    final url = options.uri.toString();
    final image =
        isImage?.call(url) ?? _isImageContentType(contentType);

    // Image responses: ship the bytes as base64 (Images tab preview)
    // instead of a text body. Only for reasonably small payloads.
    String? imageBase64;
    if (image && response?.data is Uint8List) {
      final bytes = response!.data as Uint8List;
      if (bytes.length <= maxBodySize) {
        imageBase64 = base64Encode(bytes);
      }
    }

    String? body;
    if (logBody && imageBase64 == null && !image && response?.data != null) {
      body = _bodyToString(response!.data);
    }

    plugin.logResponse(
      callId: callId,
      durationMs: durationMs,
      statusCode: response?.statusCode,
      contentType: contentType,
      body: body,
      size: body?.length,
      headers: _extractHeaders(response?.headers),
      error: error?.message,
      isImage: image,
      imageBase64: imageBase64,
    );
  }

  Map<String, String> _extractHeaders(Headers? headers) {
    if (headers == null) return {};
    final result = <String, String>{};
    headers.forEach((name, values) {
      result[name] = values.join(', ');
    });
    return result;
  }

  String? _bodyToString(dynamic data) {
    if (data == null) return null;
    String result;
    if (data is String) {
      result = data;
    } else if (data is Map || data is List) {
      try {
        result = data.toString();
      } catch (_) {
        return '[Unable to serialize body]';
      }
    } else {
      result = data.toString();
    }
    if (result.length > maxBodySize) {
      return '${result.substring(0, maxBodySize)}... [truncated]';
    }
    return result;
  }

  bool _isImageContentType(String? contentType) {
    if (contentType == null) return false;
    return contentType.startsWith('image/');
  }
}
