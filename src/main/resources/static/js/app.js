/* 同源 Ajax 统一入口：附带 CSRF；失败保留业务码，交给页面显示具体提示。 */
window.Campus = Object.freeze({
  async request(url, options = {}) {
    const target = new URL(url, window.location.href);
    if (target.origin !== window.location.origin) {
      throw new Error('仅支持同源请求');
    }
    const headers = new Headers(options.headers || {});
    headers.set('Accept', 'application/json');
    headers.set('X-Requested-With', 'XMLHttpRequest');
    const method = (options.method || 'GET').toUpperCase();
    if (!['GET', 'HEAD', 'OPTIONS', 'TRACE'].includes(method)) {
      const token = document.querySelector('meta[name="csrf-token"]')?.content;
      const header = document.querySelector('meta[name="csrf-header"]')?.content;
      if (token && header) headers.set(header, token);
    }
    const response = await fetch(target, { ...options, headers, credentials: 'same-origin' });
    const contentType = response.headers.get('Content-Type') || '';
    if (!contentType.includes('application/json')) throw new Error('服务返回异常，请稍后重试');
    const result = await response.json();
    if (!response.ok || result.code !== 0) {
      const error = new Error(result.message || '请求未完成');
      error.code = result.code;
      error.data = result.data;
      error.status = response.status;
      throw error;
    }
    return result.data;
  }
});
