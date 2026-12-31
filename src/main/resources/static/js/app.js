/* 同源 Ajax 统一入口：附带 CSRF；失败保留业务码，交给页面显示具体提示。 */
function campusUrl(url) {
  const target = new URL(url, window.location.href);
  const base = (document.querySelector('meta[name="campus-base-path"]')?.content || '/').replace(/\/$/, '');
  if (base && target.origin === window.location.origin && /^https?:$/.test(target.protocol)
      && target.pathname !== base && !target.pathname.startsWith(base + '/')) {
    target.pathname = base + target.pathname;
  }
  return target.href;
}

window.Campus = Object.freeze({
  url: campusUrl,
  async request(url, options = {}) {
    const target = new URL(campusUrl(url));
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

const contactReminder = document.querySelector('[data-contact-reminder]');
const tradeForm = contactReminder && document.getElementById(contactReminder.dataset.formId);
if (tradeForm && typeof contactReminder.showModal === 'function') {
  let continueSubmission = false;
  let submitter;
  tradeForm.addEventListener('submit', event => {
    if (continueSubmission || event.defaultPrevented) return;
    event.preventDefault();
    submitter = event.submitter;
    if (!contactReminder.open) contactReminder.showModal();
  });
  contactReminder.querySelector('[data-contact-close]').addEventListener('click', () => contactReminder.close());
  contactReminder.querySelector('[data-contact-continue]').addEventListener('click', () => {
    contactReminder.close();
    continueSubmission = true;
    try {
      tradeForm.requestSubmit(submitter || undefined);
    } finally {
      continueSubmission = false;
    }
  });
}
