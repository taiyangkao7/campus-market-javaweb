(() => {
  'use strict';
  const fallback = '/images/product-placeholder.svg';
  function replaceImage(image) {
    if (image.dataset.fallbackApplied) return;
    image.dataset.fallbackApplied = 'true';
    image.src = image.dataset.imageFallback || fallback;
  }
  document.querySelectorAll('img[data-image-fallback]').forEach(image => {
    image.addEventListener('error', () => replaceImage(image));
    if (image.complete && image.naturalWidth === 0) replaceImage(image);
  });
  document.querySelectorAll('form[data-confirm]').forEach(form => {
    form.addEventListener('submit', event => { if (!window.confirm(form.dataset.confirm)) event.preventDefault(); });
  });
  const form = document.querySelector('.catalog-form, .wanted-filters');
  if (form) {
    const min = form.querySelector('[name="minPrice"], [name="minBudget"]');
    const max = form.querySelector('[name="maxPrice"], [name="maxBudget"]');
    if (!min || !max) return;
    const validate = () => max.setCustomValidity(min.value !== '' && max.value !== '' && Number(min.value) > Number(max.value) ? '最高价格不能低于最低价格' : '');
    min.addEventListener('input', validate);
    max.addEventListener('input', validate);
  }
})();
