(() => {
    "use strict";
    for (const form of document.querySelectorAll("form[data-product-confirm]")) {
        let sending = false;
        form.addEventListener("submit", event => {
            if (sending || !window.confirm(form.dataset.productConfirm)) { event.preventDefault(); return; }
            sending = true;
        });
        window.addEventListener("pageshow", () => { sending = false; });
    }
    const main = document.getElementById("product-detail-main-image");
    if (main) for (const link of document.querySelectorAll("[data-gallery-image]")) {
        link.addEventListener("click", event => {
            event.preventDefault();
            main.src = link.getAttribute("href");
        });
    }
})();
