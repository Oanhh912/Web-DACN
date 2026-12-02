/**
 * Bookstore Interactive JavaScript Application - Bookora
 * Hoàn thiện đầy đủ Use Case "Xem và tìm kiếm sách" theo chuẩn tài liệu BA
 */

// Quản lý người dùng hiện tại & phân tách dữ liệu riêng biệt
function isUserLoggedIn() {
    if (window.CURRENT_USER && window.CURRENT_USER.username && window.CURRENT_USER.role !== 'GUEST') {
        return true;
    }
    const metaEl = document.querySelector('.dropdown-header-info, .user-meta .user-fullname, .user-dropdown');
    if (metaEl && window.CURRENT_USERNAME && window.CURRENT_USERNAME !== 'guest') {
        return true;
    }
    return false;
}

function promptLoginRequired(actionText) {
    const text = actionText || 'sử dụng tính năng này';
    const currentUrl = window.location.pathname + window.location.search;

    if (typeof showToast === 'function') {
        showToast(`⚠️ Bạn đang là Khách. Vui lòng đăng nhập để ${text}!`);
    }

    let modal = document.getElementById('guestLoginPromptModal');
    if (modal) modal.remove();

    modal = document.createElement('div');
    modal.id = 'guestLoginPromptModal';
    modal.className = 'guest-login-prompt-backdrop';
    modal.innerHTML = `
        <div class="guest-login-prompt-box">
            <button type="button" class="prompt-close-btn" onclick="document.getElementById('guestLoginPromptModal').remove()">&times;</button>
            <div class="prompt-icon-wrap">
                <i class="fas fa-user-lock"></i>
            </div>
            <h3 class="prompt-title">Yêu cầu Đăng nhập</h3>
            <p class="prompt-desc">
                Tính năng này chỉ dành cho thành viên của <strong>Bookora</strong>.<br>
                Vui lòng đăng nhập hoặc tạo tài khoản để <strong>${escapeHtml(text)}</strong>.
            </p>
            <div class="prompt-actions">
                <button type="button" class="btn-prompt-cancel" onclick="document.getElementById('guestLoginPromptModal').remove()">Để sau</button>
                <a href="login?redirect=${encodeURIComponent(currentUrl)}" class="btn-prompt-login">
                    <i class="fas fa-arrow-right-to-bracket"></i> Đăng nhập ngay
                </a>
            </div>
            <div class="prompt-footer">
                Chưa có tài khoản? <a href="register" style="color: #e05828; font-weight: 700;">Đăng ký miễn phí</a>
            </div>
        </div>
    `;
    document.body.appendChild(modal);

    modal.addEventListener('click', (e) => {
        if (e.target === modal) modal.remove();
    });
}

function getActiveUsername() {
    if (isUserLoggedIn() && window.CURRENT_USER && window.CURRENT_USER.username) {
        return window.CURRENT_USER.username.trim().toLowerCase();
    }
    return 'guest';
}

function getCartStorageKey(username) {
    const u = username || getActiveUsername();
    return 'bookstore_cart_' + u;
}

function getWishlistStorageKey(username) {
    const u = username || getActiveUsername();
    return 'bookora_wishlist_' + u;
}

function getOrderNoteStorageKey(username) {
    const u = username || getActiveUsername();
    return 'bookstore_order_note_' + u;
}

function loadCartFromStorage(username) {
    if (!isUserLoggedIn()) return [];
    const key = getCartStorageKey(username);
    try {
        const raw = localStorage.getItem(key);
        if (raw) {
            const parsed = JSON.parse(raw);
            if (Array.isArray(parsed)) {
                let changed = false;
                parsed.forEach(item => {
                    if (item.image && (item.image.includes('1532012164546') || item.id == 3)) {
                        item.image = 'https://images.unsplash.com/photo-1498050108023-c5249f4df085?w=500';
                        changed = true;
                    } else if (item.image && (item.image.includes('1507842229450') || item.id == 21)) {
                        item.image = 'https://images.unsplash.com/photo-1589829085413-56de8ae18c73?w=500';
                        changed = true;
                    }
                });
                if (changed) {
                    try { localStorage.setItem(key, JSON.stringify(parsed)); } catch(e){}
                }
            }
            return parsed;
        }
    } catch (e) {}
    return [];
}

let cart = [];
let syncCartTimer = null;

async function syncCartToBackend(items) {
    const user = getActiveUsername();
    if (!isUserLoggedIn() || user === 'guest') return;
    try {
        await fetch('/api/cart', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({ items: items })
        });
    } catch (e) {
        console.warn('[Bookora] Lỗi đồng bộ giỏ hàng tới máy chủ:', e);
    }
}

async function initUserDataContext() {
    // Luôn dọn dẹp dữ liệu guest nếu có để đảm bảo khách vãng lai không bao giờ giữ cart hay wishlist cũ
    try {
        localStorage.removeItem('bookstore_cart_guest');
        localStorage.removeItem('bookora_wishlist_guest');
        localStorage.removeItem('bookstore_cart');
        localStorage.removeItem('bookora_wishlist');
        localStorage.removeItem('bookstore_order_note');
        localStorage.removeItem('bookstore_order_note_guest');
    } catch (e) {}

    // Nếu chưa có CURRENT_USER trong window, gọi /api/me
    if (!window.CURRENT_USER) {
        try {
            const res = await fetch('/api/me');
            if (res.ok) {
                const data = await res.json();
                if (data && data.username && data.role !== 'GUEST') {
                    window.CURRENT_USER = data;
                }
            }
        } catch (e) {}
    }

    if (!isUserLoggedIn()) {
        cart = [];
        updateCartUI();
        if (typeof wlRefreshUI === 'function') wlRefreshUI();
        return;
    }

    const activeUser = getActiveUsername();
    cart = loadCartFromStorage(activeUser);

    // Đồng bộ giỏ hàng & wishlist từ máy chủ nếu đã đăng nhập
    try {
        const res = await fetch('/api/cart');
        if (res.ok) {
            const data = await res.json();
            if (data && data.success && Array.isArray(data.items)) {
                if (data.items.length > 0 || cart.length === 0) {
                    cart = data.items.map(it => ({
                        id: it.id,
                        code: it.code || ('MS' + String(it.id).padStart(3, '0')),
                        title: it.title,
                        image: it.image,
                        price: it.price,
                        formattedPrice: formatVNCurrency(it.price),
                        quantity: it.quantity,
                        stock: it.stock !== undefined ? it.stock : 10,
                        author: it.author || '',
                        publisher: it.publisher || '',
                        category: it.category || ''
                    }));
                    localStorage.setItem(getCartStorageKey(activeUser), JSON.stringify(cart));
                } else if (cart.length > 0) {
                    syncCartToBackend(cart);
                }
            }
        }
    } catch (e) {
        console.warn('[Bookora] Lỗi tải giỏ hàng từ máy chủ:', e);
    }

    try {
        const resWl = await fetch('/api/wishlist');
        if (resWl.ok) {
            const dataWl = await resWl.json();
            if (dataWl && dataWl.success && Array.isArray(dataWl.items)) {
                let localWl = wlGet();
                if (dataWl.items.length > 0 || localWl.length === 0) {
                    const wlList = dataWl.items.map(b => ({
                        id: parseInt(b.id, 10) || b.id,
                        title: b.title,
                        image: b.image,
                        price: b.price || formatVNCurrency(b.priceNum || 0)
                    }));
                    wlSave(wlList, activeUser);
                } else if (localWl.length > 0) {
                    // Nếu server chưa có nhưng local có dữ liệu, đồng bộ lên server
                    for (const b of localWl) {
                        const bid = parseInt(b.id, 10) || 0;
                        if (bid > 0) {
                            try {
                                await fetch('/api/wishlist/toggle', {
                                    method: 'POST',
                                    headers: { 'Content-Type': 'application/json' },
                                    credentials: 'include',
                                    body: JSON.stringify({ id: bid, bookId: bid, action: 'add', title: b.title, image: b.image, price: b.price })
                                });
                            } catch (err) {}
                        }
                    }
                }
            }
        }
    } catch (e) {
        console.warn('[Bookora] Lỗi tải yêu thích từ máy chủ:', e);
    }

    updateCartUI();
    if (typeof wlRefreshUI === 'function') wlRefreshUI();
}

// Cache lưu tồn kho các cuốn sách từ API/DOM
let bookStockCache = {};

async function fetchAllBooksStock() {
    try {
        const res = await fetch('/api/books');
        if (res.ok) {
            const list = await res.json();
            if (Array.isArray(list)) {
                list.forEach(b => {
                    if (b && b.id) {
                        bookStockCache[Number(b.id)] = (typeof b.stock === 'number') ? b.stock : 10;
                    }
                });
            }
        }
    } catch (e) {
        console.warn('[Bookora] Could not fetch books stock:', e);
    }
}

async function getBookStock(bookId, fallbackItem = null) {
    bookId = Number(bookId);
    if (bookStockCache[bookId] !== undefined) {
        return bookStockCache[bookId];
    }

    // Kiểm tra data-stock trong DOM (cards hoặc detail column)
    const elWithStock = document.querySelector(`[data-id="${bookId}"][data-stock]`);
    if (elWithStock && elWithStock.getAttribute('data-stock') !== null) {
        const s = parseInt(elWithStock.getAttribute('data-stock'), 10);
        if (!isNaN(s)) {
            bookStockCache[bookId] = s;
            return s;
        }
    }

    const detailCol = document.querySelector(`.detail-info-column[data-id="${bookId}"]`);
    if (detailCol && detailCol.getAttribute('data-stock') !== null) {
        const s = parseInt(detailCol.getAttribute('data-stock'), 10);
        if (!isNaN(s)) {
            bookStockCache[bookId] = s;
            return s;
        }
    }

    if (fallbackItem && typeof fallbackItem.stock === 'number') {
        bookStockCache[bookId] = fallbackItem.stock;
        return fallbackItem.stock;
    }

    // Tải từ API nếu chưa có
    try {
        const res = await fetch('/api/books');
        if (res.ok) {
            const list = await res.json();
            if (Array.isArray(list)) {
                list.forEach(b => {
                    if (b && b.id) bookStockCache[Number(b.id)] = (typeof b.stock === 'number') ? b.stock : 10;
                });
                if (bookStockCache[bookId] !== undefined) {
                    return bookStockCache[bookId];
                }
            }
        }
    } catch (e) {}

    return 10; // Fallback an toàn
}

function showStockLimitPopup(bookTitle, availableStock) {
    let backdrop = document.getElementById('stockLimitModalBackdrop');
    if (!backdrop) {
        backdrop = document.createElement('div');
        backdrop.id = 'stockLimitModalBackdrop';
        backdrop.className = 'stock-limit-modal-backdrop';
        backdrop.innerHTML = `
            <div class="stock-limit-modal" role="dialog" aria-modal="true" aria-labelledby="stockLimitModalTitle">
                <button type="button" class="stock-limit-close" onclick="closeStockLimitModal()" title="Đóng">&times;</button>
                <div class="stock-limit-icon-wrap">
                    <i class="fas fa-triangle-exclamation"></i>
                </div>
                <h3 class="stock-limit-title" id="stockLimitModalTitle">Số lượng sách không đủ</h3>
                <p class="stock-limit-msg" id="stockLimitModalMsg"></p>
                <div class="stock-limit-actions">
                    <button type="button" class="btn-stock-limit-ok" onclick="closeStockLimitModal()">Đã hiểu</button>
                </div>
            </div>
        `;
        document.body.appendChild(backdrop);
        backdrop.addEventListener('click', (e) => {
            if (e.target === backdrop) closeStockLimitModal();
        });
        document.addEventListener('keydown', (e) => {
            if (e.key === 'Escape') closeStockLimitModal();
        });
    }

    const msgEl = document.getElementById('stockLimitModalMsg');
    if (msgEl) {
        msgEl.innerHTML = `Rất tiếc, số lượng sách không đủ để đáp ứng yêu cầu của bạn.`;
    }

    backdrop.style.display = 'flex';
    document.body.style.overflow = 'hidden';

    if (typeof showToast === 'function') {
        showToast(`⚠️ Số lượng sách không đủ!`);
    }
}

function closeStockLimitModal() {
    const backdrop = document.getElementById('stockLimitModalBackdrop');
    if (backdrop) {
        backdrop.style.display = 'none';
    }
    document.body.style.overflow = '';
}

function clampCartQuantitiesToStock() {
    let changed = false;
    cart.forEach(item => {
        const stock = bookStockCache[Number(item.id)] !== undefined ? bookStockCache[Number(item.id)] : (typeof item.stock === 'number' ? item.stock : 10);
        item.stock = stock;
        if (item.quantity > stock) {
            item.quantity = stock;
            changed = true;
        }
    });
    if (changed) {
        saveCart();
    }
}

function formatVNCurrency(amount) {
    if (typeof amount !== 'number') amount = Number(amount) || 0;
    return new Intl.NumberFormat('vi-VN').format(amount) + ' đ';
}

function formatMoney(amount) {
    return formatVNCurrency(amount);
}

document.addEventListener('DOMContentLoaded', () => {
    initUserDataContext().then(() => {
        fetchAllBooksStock().then(() => {
            clampCartQuantitiesToStock();
            if (typeof updateCartUI === 'function') updateCartUI();
        });
    });
    if (typeof initPasswordToggle === 'function') initPasswordToggle();
    if (typeof initQuickLoginPills === 'function') initQuickLoginPills();
    if (typeof initUserDropdown === 'function') initUserDropdown();
    if (typeof initCategoryPills === 'function') initCategoryPills();
    if (typeof initLiveSearchAndSuggestions === 'function') initLiveSearchAndSuggestions();
    if (typeof initMultiFilters === 'function') initMultiFilters();
    if (typeof initModalListeners === 'function') initModalListeners();
    if (typeof initChatbotWidget === 'function') initChatbotWidget();
    if (typeof initCartPopoverListeners === 'function') initCartPopoverListeners();
    if (typeof initCartPage === 'function') initCartPage();
    if (typeof initBannerSlider === 'function') initBannerSlider();
    if (typeof updateCartUI === 'function') updateCartUI();
});

/* ==========================================================================
   BANNER SLIDER CAROUSEL LOGIC
   ========================================================================== */
let currentBannerIndex = 0;
let bannerAutoPlayTimer = null;

function initBannerSlider() {
    const sliderContainer = document.getElementById('mainBannerSlider');
    if (!sliderContainer) return;

    // Tự động chuyển banner sau 4.5 giây
    startBannerAutoPlay();

    // Dừng tự động chuyển khi di chuột vào slider
    sliderContainer.addEventListener('mouseenter', () => {
        stopBannerAutoPlay();
    });

    // Tiếp tục tự động chuyển khi rê chuột ra ngoài
    sliderContainer.addEventListener('mouseleave', () => {
        startBannerAutoPlay();
    });

    // Thêm hỗ trợ vuốt cảm ứng trên thiết bị di động (Mobile Swipe)
    let touchStartX = 0;
    let touchEndX = 0;
    sliderContainer.addEventListener('touchstart', (e) => {
        touchStartX = e.changedTouches[0].screenX;
    }, { passive: true });

    sliderContainer.addEventListener('touchend', (e) => {
        touchEndX = e.changedTouches[0].screenX;
        if (touchStartX - touchEndX > 40) {
            moveBannerSlide(1);
        } else if (touchEndX - touchStartX > 40) {
            moveBannerSlide(-1);
        }
    }, { passive: true });
}

function updateBannerSlider() {
    const wrapper = document.querySelector('.banner-slider-wrapper');
    const dots = document.querySelectorAll('.banner-dot');
    const slides = document.querySelectorAll('.banner-slide');
    if (!wrapper || slides.length === 0) return;

    const totalSlides = slides.length;
    currentBannerIndex = (currentBannerIndex + totalSlides) % totalSlides;

    // Chuyển vị trí slide
    wrapper.style.transform = `translateX(-${currentBannerIndex * 100}%)`;

    // Cập nhật chấm indicator active
    dots.forEach((dot, idx) => {
        if (idx === currentBannerIndex) {
            dot.classList.add('active');
        } else {
            dot.classList.remove('active');
        }
    });
}

function moveBannerSlide(direction) {
    const slides = document.querySelectorAll('.banner-slide');
    if (slides.length === 0) return;
    currentBannerIndex = (currentBannerIndex + direction + slides.length) % slides.length;
    updateBannerSlider();
}

function goToBannerSlide(index) {
    const slides = document.querySelectorAll('.banner-slide');
    if (index >= 0 && index < slides.length) {
        currentBannerIndex = index;
        updateBannerSlider();
    }
}

function startBannerAutoPlay() {
    stopBannerAutoPlay();
    bannerAutoPlayTimer = setInterval(() => {
        moveBannerSlide(1);
    }, 4500);
}

function stopBannerAutoPlay() {
    if (bannerAutoPlayTimer) {
        clearInterval(bannerAutoPlayTimer);
        bannerAutoPlayTimer = null;
    }
}

/* ==========================================================================
   1. LOGIN PAGE SCRIPTS
   ========================================================================== */
function initPasswordToggle() {
    const toggleBtn = document.getElementById('togglePassword');
    const passwordInput = document.getElementById('password');
    if (!toggleBtn || !passwordInput) return;

    toggleBtn.addEventListener('click', () => {
        const type = passwordInput.getAttribute('type') === 'password' ? 'text' : 'password';
        passwordInput.setAttribute('type', type);
        toggleBtn.innerHTML = type === 'password' 
            ? '<i class="fas fa-eye"></i>' 
            : '<i class="fas fa-eye-slash"></i>';
    });
}

function initQuickLoginPills() {
    const pills = document.querySelectorAll('.quick-pill');
    const usernameInput = document.getElementById('username');
    const passwordInput = document.getElementById('password');

    pills.forEach(pill => {
        pill.addEventListener('click', () => {
            const user = pill.getAttribute('data-user');
            const pass = pill.getAttribute('data-pass');
            if (usernameInput) usernameInput.value = user;
            if (passwordInput) passwordInput.value = pass;

            // Hiệu ứng nháy nhẹ ô input
            if (usernameInput) {
                usernameInput.focus();
                usernameInput.style.borderColor = '#4338ca';
                setTimeout(() => usernameInput.style.borderColor = '', 500);
            }
        });
    });
}

/* ==========================================================================
   2. USER DROPDOWN & LOGOUT
   ========================================================================== */
function initUserDropdown() {
    const trigger = document.getElementById('userMenuTrigger');
    const dropdown = document.getElementById('userMenuDropdown');
    if (!trigger || !dropdown) return;

    trigger.addEventListener('click', (e) => {
        e.stopPropagation();
        const wl = document.getElementById('wishlistPopover');
        if (wl) wl.classList.remove('show');
        const cartPop = document.getElementById('cartPopover');
        if (cartPop) cartPop.classList.remove('show', 'active', 'open');
        dropdown.classList.toggle('show');
    });

    document.addEventListener('click', (e) => {
        if (!dropdown.contains(e.target) && !trigger.contains(e.target)) {
            dropdown.classList.remove('show');
        }
    });
}

/* ==========================================================================
   3. LIVE SEARCH & GỢI Ý TÌM KIẾM (LUỒNG CƠ BẢN 1: SACH, DANH_MUC, KHUYEN_MAI)
   ========================================================================== */
/* ==========================================================================
   3. LIVE SEARCH & GỢI Ý TÌM KIẾM (HIỂN THỊ DANH SÁCH SÁCH THEO ĐÚNG ẢNH MẪU)
   ========================================================================== */
function initLiveSearchAndSuggestions() {
    const searchInput = document.getElementById('searchInput');
    const suggestionsDropdown = document.getElementById('searchSuggestionsDropdown');
    const btnSearch = document.getElementById('btnSearchSubmit');
    const searchForm = document.getElementById('searchForm');
    if (!searchInput) return;

    let debounceTimer;

    searchInput.addEventListener('input', (e) => {
        clearTimeout(debounceTimer);
        const query = e.target.value.trim();

        if (query.length < 1) {
            if (suggestionsDropdown) suggestionsDropdown.style.display = 'none';
            onFilterChange();
            return;
        }

        debounceTimer = setTimeout(() => {
            fetchSearchSuggestions(query);
            onFilterChange();
        }, 180);
    });

    // Bấm nút Tìm kiếm
    if (btnSearch) {
        btnSearch.addEventListener('click', (e) => {
            e.preventDefault();
            submitFullSearch(searchInput.value.trim());
        });
    }

    // Submit form tìm kiếm khi nhấn Enter
    if (searchForm) {
        searchForm.addEventListener('submit', (e) => {
            e.preventDefault();
            submitFullSearch(searchInput.value.trim());
        });
    }

    // Ẩn dropdown khi click ra ngoài
    document.addEventListener('click', (e) => {
        if (suggestionsDropdown && !searchInput.contains(e.target) && !suggestionsDropdown.contains(e.target)) {
            suggestionsDropdown.style.display = 'none';
        }
    });

    // Hiện lại dropdown nếu input có chữ khi focus
    searchInput.addEventListener('focus', () => {
        if (searchInput.value.trim().length >= 1 && suggestionsDropdown && suggestionsDropdown.innerHTML.trim() !== '') {
            suggestionsDropdown.style.display = 'block';
        }
    });

    // Đóng dropdown khi nhấn Escape
    searchInput.addEventListener('keydown', (e) => {
        if (e.key === 'Escape' && suggestionsDropdown) {
            suggestionsDropdown.style.display = 'none';
        }
    });
}

/**
 * Định dạng tiền tệ VNĐ chuẩn dấu phẩy phân cách ngàn (Ví dụ: 100,000đ)
 */
function formatVNCurrency(price) {
    if (price === undefined || price === null || isNaN(price)) return '0đ';
    return Number(price).toLocaleString('en-US') + 'đ';
}

/**
 * Xử lý khi nhấn Xem thêm sản phẩm hoặc bấm nút Tìm kiếm
 */
function submitFullSearch(query) {
    hideSuggestions();
    const searchInput = document.getElementById('searchInput');
    if (searchInput && query !== undefined && query !== null) {
        searchInput.value = query;
    }
    onFilterChange();
    const target = document.getElementById('bookGrid') || document.querySelector('.books-section');
    if (target) {
        target.scrollIntoView({ behavior: 'smooth', block: 'start' });
    }
}

/**
 * Gọi API /api/suggestions để lấy danh sách gợi ý sách
 */
async function fetchSearchSuggestions(query) {
    const dropdown = document.getElementById('searchSuggestionsDropdown');
    if (!dropdown) return;

    try {
        const response = await fetch(`/api/suggestions?q=${encodeURIComponent(query)}`);
        if (response.ok) {
            const data = await response.json();
            renderSuggestions(data, query);
            return;
        }
    } catch (err) {
        // Fallback: Gợi ý trực tiếp từ các thẻ sách có sẵn trên DOM
        renderFallbackSuggestions(query);
    }
}

/**
 * Hiển thị danh sách gợi ý sách chuẩn theo giao diện ảnh mẫu:
 * - Ảnh bìa sách bên trái
 * - Tiêu đề sách
 * - Giá bán hiện tại in đậm kèm giá gốc gạch ngang (nếu có giảm giá)
 * - Dưới cùng là nút "Xem thêm ... sản phẩm"
 */
function renderSuggestions(data, query) {
    const dropdown = document.getElementById('searchSuggestionsDropdown');
    if (!dropdown) return;

    const books = (data && data.books) ? data.books : [];
    const totalMatches = (data && data.totalMatches !== undefined) ? data.totalMatches : books.length;

    if (books.length === 0) {
        dropdown.innerHTML = `
            <div class="search-suggest-empty">
                <i class="fas fa-search" style="color: #9ca3af;"></i>
                <span>Không tìm thấy sản phẩm nào phù hợp với "<strong>${escapeHtml(query)}</strong>"</span>
            </div>
        `;
        dropdown.style.display = 'block';
        return;
    }

    let html = `
        <div class="search-suggest-list">
            ${books.map(b => {
                const priceFormatted = formatVNCurrency(b.price);
                const hasDiscount = b.originalPrice && b.originalPrice > b.price;
                const origPriceFormatted = hasDiscount ? formatVNCurrency(b.originalPrice) : '';

                return `
                    <div class="search-suggest-item" onclick="goToBookDetail(${b.id}); hideSuggestions();">
                        <img src="${b.image}" alt="${escapeHtml(b.title)}" class="search-suggest-thumb" 
                             onerror="this.src='https://images.unsplash.com/photo-1544947950-fa07a98d237f?w=100';">
                        <div class="search-suggest-info">
                            <div class="search-suggest-title" title="${escapeHtml(b.title)}">${escapeHtml(b.title)}</div>
                            <div class="search-suggest-price-row">
                                <span class="search-suggest-price">${priceFormatted}</span>
                                ${hasDiscount ? `<span class="search-suggest-original-price">${origPriceFormatted}</span>` : ''}
                            </div>
                        </div>
                    </div>
                `;
            }).join('')}
        </div>
    `;

    // Thanh chân trang: Xem thêm [N] sản phẩm (chuẩn theo ảnh mẫu của người dùng)
    const countDisplay = totalMatches > 0 ? totalMatches : books.length;
    html += `
        <div class="search-suggest-footer" onclick="submitFullSearch('${escapeHtml(query)}')">
            <span>Xem thêm ${countDisplay} sản phẩm</span>
        </div>
    `;

    dropdown.innerHTML = html;
    dropdown.style.display = 'block';
}

function renderFallbackSuggestions(query) {
    const dropdown = document.getElementById('searchSuggestionsDropdown');
    const cards = Array.from(document.querySelectorAll('.book-card'));
    const qLower = query.toLowerCase();

    const matched = cards.filter(card => {
        const title = (card.getAttribute('data-title') || '').toLowerCase();
        const author = (card.getAttribute('data-author') || '').toLowerCase();
        const code = (card.getAttribute('data-code') || '').toLowerCase();
        const category = (card.getAttribute('data-category') || '').toLowerCase();
        const publisher = (card.getAttribute('data-publisher') || '').toLowerCase();
        return title.includes(qLower) || author.includes(qLower) || code.includes(qLower) || category.includes(qLower) || publisher.includes(qLower);
    });

    if (matched.length === 0) {
        renderSuggestions({ books: [], totalMatches: 0 }, query);
        return;
    }

    const books = matched.slice(0, 5).map(card => {
        const price = parseFloat(card.getAttribute('data-price')) || 0;
        const origPrice = parseFloat(card.getAttribute('data-original-price')) || 0;
        return {
            id: parseInt(card.getAttribute('data-id')),
            title: card.getAttribute('data-title'),
            author: card.getAttribute('data-author'),
            publisher: card.getAttribute('data-publisher') || 'NXB Trẻ',
            price: price,
            originalPrice: origPrice,
            image: card.getAttribute('data-image'),
            isOutOfStock: card.getAttribute('data-is-out-of-stock') === 'true'
        };
    });

    renderSuggestions({ books, totalMatches: matched.length }, query);
}

function hideSuggestions() {
    const dropdown = document.getElementById('searchSuggestionsDropdown');
    if (dropdown) dropdown.style.display = 'none';
}

function selectSuggestionCategory(category) {
    hideSuggestions();
    const pills = document.querySelectorAll('.category-pill');
    pills.forEach(p => {
        if (p.getAttribute('data-category').toLowerCase() === category.toLowerCase()) {
            p.click();
        }
    });
}

/* ==========================================================================
   4. BỘ LỌC ĐA TIÊU CHÍ (LUỒNG RẼ NHÁNH 3a) & HIỂN THỊ DANH SÁCH (LUỒNG CƠ BẢN 3)
   ========================================================================== */
function initCategoryPills() {
    const pills = document.querySelectorAll('.category-pill');
    pills.forEach(pill => {
        pill.addEventListener('click', (e) => {
            e.preventDefault();
            pills.forEach(p => p.classList.remove('active'));
            pill.classList.add('active');
            const cat = pill.getAttribute('data-category') || pill.textContent.trim();
            onFilterChange(cat);
        });
    });

    // Tự động kích hoạt pill nếu có query param ?category= hoặc ?the_loai= trên URL
    try {
        const urlParams = new URLSearchParams(window.location.search);
        const catParam = urlParams.get('category') || urlParams.get('the_loai') || urlParams.get('type');
        if (catParam) {
            const targetPill = Array.from(pills).find(p => {
                const cat = p.getAttribute('data-category') || p.textContent.trim();
                return cat.toLowerCase() === catParam.toLowerCase();
            });
            if (targetPill) {
                pills.forEach(p => p.classList.remove('active'));
                targetPill.classList.add('active');
                onFilterChange(catParam);
            }
        }
    } catch (e) { }
}

function initMultiFilters() {
    const selects = ['filterAuthor', 'filterPublisher', 'filterPrice', 'filterStock'];
    selects.forEach(id => {
        const el = document.getElementById(id);
        if (el) {
            el.addEventListener('change', () => onFilterChange());
        }
    });
}

/**
 * Kiểm tra xem danh mục sách trong DB/Card có khớp với danh mục được người dùng chọn không
 */
function isCategoryMatch(bookCategory, targetCategory) {
    if (!targetCategory || targetCategory === 'Tất cả' || targetCategory === 'Tất cả sách') return true;
    if (!bookCategory) return false;

    // Chuẩn hóa và giải mã HTML entities nếu có (&amp; -> &)
    const cleanStr = (s) => (s || '').replace(/&amp;/g, '&')
                                     .replace(/&lt;/g, '<')
                                     .replace(/&gt;/g, '>')
                                     .replace(/&quot;/g, '"')
                                     .trim();

    const bCat = cleanStr(bookCategory).toLowerCase();
    const tCat = cleanStr(targetCategory).toLowerCase();

    if (bCat === tCat) return true;
    if (bCat.includes(tCat) || tCat.includes(bCat)) return true;

    const bNorm = removeDiacritics(bCat);
    const tNorm = removeDiacritics(tCat);
    if (bNorm === tNorm || bNorm.includes(tNorm) || tNorm.includes(bNorm)) return true;

    // Mapping đồng nghĩa và nhóm liên quan theo danh mục sách thực tế của Bookora
    const categoryMap = {
        'văn học': ['văn học', 'tiểu thuyết', 'tản văn', 'truyện', 'kinh điển', 'bố già', 'nguyễn nhật ánh'],
        'kinh tế': ['kinh tế', 'tài chính', 'quản trị', 'đầu tư', 'kinh doanh', 'khởi nghiệp'],
        'kỹ năng sống': ['kỹ năng', 'kỹ năng sống', 'phát triển bản thân', 'đắc nhân tâm', 'thói quen', 'hạt giống tâm hồn', 'tâm lý - kỹ năng sống'],
        'tâm lý học': ['tâm lý', 'tâm lý học', 'tư duy', 'cảm xúc', 'dám bị ghét', 'đọc vị', 'tâm lý - kỹ năng sống'],
        'công nghệ': ['công nghệ', 'tin học', 'lập trình', 'code', 'phần mềm', 'developer', 'công nghệ thông tin'],
        'công nghệ thông tin': ['công nghệ', 'tin học', 'lập trình', 'code', 'phần mềm', 'developer', 'công nghệ thông tin'],
        'tâm linh & đời sống': ['tâm linh', 'đời sống', 'nhân quả', 'bình an', 'hiện tại', 'gia đình'],
        'khoa học': ['khoa học', 'vũ trụ', 'sapiens', 'lịch sử', 'vật lý', 'tri thức'],
        'trinh thám': ['trinh thám', 'kỳ án', 'bí ẩn', 'vụ án', 'hình sự'],
        'sách thiếu nhi': ['thiếu nhi', 'trẻ em', 'truyện tranh', 'cổ tích'],
        'truyện tranh': ['truyện tranh', 'manga', 'comic', 'thiếu nhi']
    };

    if (categoryMap[tCat]) {
        return categoryMap[tCat].some(kw => bCat.includes(kw) || bNorm.includes(removeDiacritics(kw)));
    }
    return false;
}

/**
 * Xử lý lọc client-side kết hợp toàn diện 5 tiêu chí:
 * Danh mục, Tác giả, Nhà xuất bản, Khoảng giá, Tồn kho (Bảng KHO) + Từ khóa tìm kiếm
 */
function onFilterChange(forcedCategory) {
    const cards = document.querySelectorAll('.book-card');
    const searchInput = document.getElementById('searchInput');
    const keyword = searchInput ? searchInput.value.trim().toLowerCase() : '';

    // Xác định Danh mục đang chọn: Ưu tiên forcedCategory -> pill có class active -> 'Tất cả'
    let selectedCategory = forcedCategory;
    if (!selectedCategory) {
        const activeCatEl = document.querySelector('.category-pill.active');
        selectedCategory = activeCatEl ? (activeCatEl.getAttribute('data-category') || activeCatEl.textContent.trim()) : 'Tất cả';
    }

    // Cập nhật Tiêu đề danh mục hiển thị
    const titleEl = document.getElementById('selectedCategoryTitle');
    if (titleEl) {
        titleEl.textContent = (!selectedCategory || selectedCategory === 'Tất cả' || selectedCategory === 'Tất cả sách')
            ? 'Tủ Sách Nổi Bật Dành Cho Bạn'
            : selectedCategory;
    }

    const authorSelect = document.getElementById('filterAuthor');
    const selectedAuthor = authorSelect ? authorSelect.value : 'Tất cả';

    const publisherSelect = document.getElementById('filterPublisher');
    const selectedPublisher = publisherSelect ? publisherSelect.value : 'Tất cả';

    const priceSelect = document.getElementById('filterPrice');
    const selectedPrice = priceSelect ? priceSelect.value : 'all';

    const stockSelect = document.getElementById('filterStock');
    const selectedStock = stockSelect ? stockSelect.value : 'all';

    let minPrice = 0;
    let maxPrice = Infinity;
    if (selectedPrice !== 'all') {
        const parts = selectedPrice.split('-');
        if (parts.length === 2) {
            minPrice = parseFloat(parts[0]);
            maxPrice = parseFloat(parts[1]);
        }
    }

    let visibleCount = 0;

    cards.forEach(card => {
        const title = (card.getAttribute('data-title') || '').toLowerCase();
        const author = (card.getAttribute('data-author') || '').toLowerCase();
        const publisher = (card.getAttribute('data-publisher') || '').toLowerCase();
        const code = (card.getAttribute('data-code') || '').toLowerCase();
        const category = card.getAttribute('data-category') || '';
        const desc = (card.getAttribute('data-desc') || '').toLowerCase();
        const promo = (card.getAttribute('data-promotion') || '').toLowerCase();
        const price = parseFloat(card.getAttribute('data-price')) || 0;
        const isOutOfStock = (card.getAttribute('data-is-out-of-stock') === 'true') || (card.getAttribute('data-out-of-stock') === 'true');

        // 1. Kiểm tra Danh mục
        const matchCat = isCategoryMatch(category, selectedCategory);

        // 2. Kiểm tra Từ khóa
        const kwNorm = removeDiacritics(keyword);
        const isGenericBook = kwNorm === 'sach' || kwNorm === 'book';

        const matchKeyword = (!keyword || isGenericBook || 
            title.includes(keyword) || 
            author.includes(keyword) || 
            publisher.includes(keyword) || 
            code.includes(keyword) ||
            category.toLowerCase().includes(keyword) ||
            desc.includes(keyword) ||
            promo.includes(keyword) ||
            removeDiacritics(title).includes(kwNorm) ||
            removeDiacritics(author).includes(kwNorm) ||
            removeDiacritics(category).includes(kwNorm) ||
            removeDiacritics(desc).includes(kwNorm)
        );

        // 3. Kiểm tra Tác giả
        const matchAuthor = (selectedAuthor === 'Tất cả' || author.toLowerCase() === selectedAuthor.toLowerCase());

        // 4. Kiểm tra Nhà xuất bản
        const matchPublisher = (selectedPublisher === 'Tất cả' || publisher.toLowerCase() === selectedPublisher.toLowerCase());

        // 5. Kiểm tra Khoảng giá
        const matchPrice = (price >= minPrice && price <= maxPrice);

        // 6. Kiểm tra Tồn kho
        let matchStock = true;
        if (selectedStock === 'in_stock') {
            matchStock = !isOutOfStock;
        } else if (selectedStock === 'out_of_stock') {
            matchStock = isOutOfStock;
        }

        if (matchCat && matchKeyword && matchAuthor && matchPublisher && matchPrice && matchStock) {
            card.style.display = 'flex';
            visibleCount++;
        } else {
            card.style.display = 'none';
        }
    });

    // Cập nhật số lượng sách hiển thị
    const countElem = document.getElementById('bookCountDisplay');
    if (countElem) {
        countElem.textContent = visibleCount;
    }

    updateEmptyState(visibleCount, keyword);
}

/**
 * Xử lý sắp xếp sản phẩm (Chuẩn ảnh mẫu 2)
 */
function onSortChange(sortValue) {
    const grid = document.getElementById('bookGrid');
    if (!grid) return;
    const cards = Array.from(grid.querySelectorAll('.book-card'));

    cards.sort((a, b) => {
        const priceA = parseFloat(a.getAttribute('data-price')) || 0;
        const priceB = parseFloat(b.getAttribute('data-price')) || 0;
        const ratingA = parseFloat(a.getAttribute('data-rating')) || 0;
        const ratingB = parseFloat(b.getAttribute('data-rating')) || 0;
        const idA = parseInt(a.getAttribute('data-id')) || 0;
        const idB = parseInt(b.getAttribute('data-id')) || 0;

        if (sortValue === 'price_asc') return priceA - priceB;
        if (sortValue === 'price_desc') return priceB - priceA;
        if (sortValue === 'rating') return ratingB - ratingA;
        if (sortValue === 'bestseller') return ratingB - ratingA;
        return idB - idA; // Mới nhất
    });

    cards.forEach(card => grid.appendChild(card));
    showToast('Đã sắp xếp danh sách sản phẩm');

}



/**
 * Hiển thị khối không tìm thấy sản phẩm phù hợp khi kết quả = 0 (Luồng 2a.1 & 2a.2)
 */
function updateEmptyState(visibleCount, keyword) {
    const bookGrid = document.getElementById('bookGrid');
    if (!bookGrid) return;

    let emptyElem = document.getElementById('clientEmptyState');

    if (visibleCount === 0) {
        if (!emptyElem) {
            emptyElem = document.createElement('div');
            emptyElem.id = 'clientEmptyState';
            emptyElem.className = 'no-books-found';
            bookGrid.appendChild(emptyElem);
        }
        emptyElem.style.display = 'flex';
        emptyElem.innerHTML = `
            <div class="empty-icon-wrap"><i class="fas fa-book-open"></i></div>
            <h3 class="empty-title">Không có sách phù hợp với tiêu chí đã chọn</h3>
            <div class="empty-ai-suggestion">
                <div class="empty-ai-msg" onclick="openChatbot('Gợi ý sách cho tôi${keyword ? ': ' + escapeHtml(keyword) : ''}')">
                    <i class="fas fa-robot ai-robot-icon"></i>
                    <span>Gợi ý: Bạn có thể tìm kiếm bằng Chatbot AI!</span>
                </div>
                <div class="empty-ai-action">
                    <button type="button" class="btn-empty-ai" onclick="openChatbot('Gợi ý sách cho tôi${keyword ? ' với từ khóa: ' + escapeHtml(keyword) : ''}')">
                        <i class="fas fa-comments"></i> Hỏi Chatbot AI tư vấn ngay
                    </button>
                    <button type="button" class="btn-empty-reset" onclick="resetAllFilters()">
                        <i class="fas fa-rotate-left"></i> Đặt lại bộ lọc
                    </button>
                </div>
            </div>
        `;
    } else {
        if (emptyElem) {
            emptyElem.style.display = 'none';
        }
    }
}

/**
 * Đặt lại tất cả các bộ lọc về mặc định ban đầu
 */
function resetAllFilters() {
    const searchInput = document.getElementById('searchInput');
    if (searchInput) searchInput.value = '';

    const authorSelect = document.getElementById('filterAuthor');
    if (authorSelect) authorSelect.value = 'Tất cả';

    const pubSelect = document.getElementById('filterPublisher');
    if (pubSelect) pubSelect.value = 'Tất cả';

    const priceSelect = document.getElementById('filterPrice');
    if (priceSelect) priceSelect.value = 'all';

    const stockSelect = document.getElementById('filterStock');
    if (stockSelect) stockSelect.value = 'all';

    const pills = document.querySelectorAll('.category-pill');
    pills.forEach((p, idx) => {
        if (idx === 0) p.classList.add('active');
        else p.classList.remove('active');
    });

    hideSuggestions();
    onFilterChange();
    showToast('Đã đặt lại toàn bộ bộ lọc!');
}

/* ==========================================================================
   5. QUICK VIEW MODAL - ĐẦY ĐỦ 9 THÔNG TIN THEO BA & XỬ LÝ HẾT HÀNG (LUỒNG 4 & 4a)
   ========================================================================== */
let currentModalBook = null;

function goToBookDetail(bookId) {
    if (!bookId) return;
    window.location.href = 'book?id=' + bookId;
}

function quickViewBook(bookId) {
    goToBookDetail(bookId);
}

async function openQuickView(bookId) {
    if (!bookId) return;
    goToBookDetail(bookId);
    return;
    bookId = Number(bookId);
    let card = document.querySelector(`.book-card[data-id="${bookId}"]`);
    
    let bookData = null;
    if (card) {
        const isOutOfStock = card.classList.contains('is-out-of-stock') || 
                             card.getAttribute('data-is-out-of-stock') === 'true' || 
                             card.getAttribute('data-out-of-stock') === 'true';
        const stockCount = parseInt(card.getAttribute('data-stock')) || (isOutOfStock ? 0 : 20);
        const publisher = card.getAttribute('data-publisher') || 'NXB Tri Thức';
        const promotion = card.getAttribute('data-promotion') || 'Tặng kèm Bookmark độc quyền Bookora';
        const originalPrice = parseFloat(card.getAttribute('data-original-price')) || 0;
        const price = parseFloat(card.getAttribute('data-price')) || 0;
        const formattedPrice = card.getAttribute('data-formatted-price') || formatVNCurrency(price);

        bookData = {
            id: bookId,
            code: card.getAttribute('data-code') || ('MS' + String(bookId).padStart(3, '0')),
            title: card.getAttribute('data-title') || 'Sách Bookora',
            author: card.getAttribute('data-author') || 'Nhiều tác giả',
            publisher: publisher,
            price: price,
            originalPrice: originalPrice,
            formattedPrice: formattedPrice,
            category: card.getAttribute('data-category') || 'Tổng hợp',
            image: card.getAttribute('data-image') || (card.querySelector('img') ? card.querySelector('img').src : ''),
            desc: card.getAttribute('data-desc') || 'Tác phẩm chọn lọc đặc sắc được phát hành chính hãng tại Bookora.',
            rating: card.getAttribute('data-rating') || '4.9',
            reviewCount: card.getAttribute('data-review-count') || '120',
            stock: stockCount,
            isOutOfStock: isOutOfStock,
            promotion: promotion
        };
    } else {
        try {
            const res = await fetch(`/api/books?q=`);
            if (res.ok) {
                const list = await res.json();
                const found = list.find(b => b.id === bookId);
                if (found) {
                    bookData = {
                        id: found.id,
                        code: found.code,
                        title: found.title,
                        author: found.author,
                        publisher: found.publisher,
                        price: found.price,
                        originalPrice: found.originalPrice,
                        formattedPrice: found.formattedPrice || formatVNCurrency(found.price),
                        category: found.category,
                        image: found.image,
                        desc: found.description,
                        rating: String(found.rating || 5.0),
                        reviewCount: String(found.reviewCount || 100),
                        stock: found.stock,
                        isOutOfStock: found.isOutOfStock,
                        promotion: found.promotion || 'Tặng kèm Bookmark độc quyền Bookora'
                    };
                }
            }
        } catch (e) {
            console.error('Failed to fetch book data for quickview:', e);
        }
    }

    if (!bookData) {
        goToBookDetail(bookId);
        return;
    }

    currentModalBook = bookData;

    // 1. Cập nhật Ảnh bìa
    const coverEl = document.getElementById('modalCover');
    if (coverEl) coverEl.src = currentModalBook.image;

    // 2. Tên sách
    const titleEl = document.getElementById('modalTitle');
    if (titleEl) titleEl.textContent = currentModalBook.title;

    // 3. Giá bán & Giá gốc
    const priceEl = document.getElementById('modalPrice');
    if (priceEl) priceEl.textContent = currentModalBook.formattedPrice;

    const origPriceEl = document.getElementById('modalOriginalPrice');
    const discountTagEl = document.getElementById('modalDiscountTag');
    if (origPriceEl) {
        if (currentModalBook.originalPrice > currentModalBook.price) {
            origPriceEl.textContent = formatMoney(currentModalBook.originalPrice);
            origPriceEl.style.display = 'inline';
            if (discountTagEl) {
                const discount = Math.round((currentModalBook.originalPrice - currentModalBook.price) / currentModalBook.originalPrice * 100);
                discountTagEl.textContent = `-${discount}%`;
                discountTagEl.style.display = 'inline-block';
            }
        } else {
            origPriceEl.style.display = 'none';
            if (discountTagEl) discountTagEl.style.display = 'none';
        }
    }

    // 4. Tác giả
    const authorEl = document.getElementById('modalAuthor');
    if (authorEl) authorEl.textContent = currentModalBook.author;

    // 5. Nhà xuất bản
    const pubEl = document.getElementById('modalPublisher');
    if (pubEl) pubEl.textContent = currentModalBook.publisher;

    // 6. Danh mục & Mã sách
    const catEl = document.getElementById('modalCategory');
    if (catEl) catEl.textContent = currentModalBook.category;

    const codeEl = document.getElementById('modalCode');
    if (codeEl) codeEl.innerHTML = `<i class="fas fa-barcode"></i> Mã: ${currentModalBook.code}`;

    // 7. Mô tả tóm tắt
    const descEl = document.getElementById('modalDesc');
    if (descEl) descEl.textContent = currentModalBook.desc;

    // 8. Đánh giá sao
    const ratingEl = document.getElementById('modalRating');
    const reviewCountEl = document.getElementById('modalReviewCount');
    const ratingMetaItem = (ratingEl && ratingEl.closest('.modal-meta-item')) || (reviewCountEl && reviewCountEl.closest('.modal-meta-item'));
    const revCount = parseInt(currentModalBook.reviewCount) || 0;

    if (revCount <= 0) {
        if (ratingMetaItem) {
            ratingMetaItem.innerHTML = `<i class="far fa-star" style="color: #cbd5e1;"></i> <span>Đánh giá: <em style="color: #94a3b8; font-weight: normal; font-style: italic;">Hiện chưa có đánh giá nào</em></span>`;
        }
    } else {
        if (ratingMetaItem) {
            ratingMetaItem.innerHTML = `<i class="fas fa-star" style="color: #f59e0b;"></i> <span>Đánh giá: <strong id="modalRating">${currentModalBook.rating}</strong> <span id="modalReviewCount" style="color: #64748b; font-size: 12px;">(${revCount} đánh giá)</span></span>`;
        }
    }

    // 9. Tồn kho & Trạng thái kho
    const stockTextEl = document.getElementById('modalStockText');
    const stockBadgeEl = document.getElementById('modalStockBadge');
    const btnAddToCart = document.getElementById('btnModalAddToCart');
    const btnBuyNow = document.getElementById('btnModalBuyNow');
    const btnNotify = document.getElementById('btnModalNotify');
    const qtyControl = document.getElementById('modalQtyControl') || document.querySelector('.modal-qty-box');

    if (currentModalBook.isOutOfStock) {
        if (stockTextEl) stockTextEl.textContent = 'Hết hàng (0 cuốn)';
        if (stockBadgeEl) {
            stockBadgeEl.className = 'modal-stock-badge out-of-stock';
            stockBadgeEl.innerHTML = '<i class="fas fa-circle-exclamation"></i> Hết hàng trong kho (0 cuốn)';
        }
        if (btnAddToCart) btnAddToCart.style.display = 'none';
        if (btnBuyNow) btnBuyNow.style.display = 'none';
        if (qtyControl) qtyControl.style.display = 'none';
        if (btnNotify) {
            btnNotify.style.display = 'inline-flex';
            btnNotify.textContent = 'Báo Khi Có Hàng Lại';
        }
    } else {
        if (stockTextEl) stockTextEl.textContent = `Còn hàng (${currentModalBook.stock} cuốn)`;
        if (stockBadgeEl) {
            stockBadgeEl.className = 'modal-stock-badge in-stock';
            stockBadgeEl.innerHTML = `<i class="fas fa-check-circle"></i> Còn hàng trong kho (${currentModalBook.stock} cuốn)`;
        }
        if (btnAddToCart) {
            btnAddToCart.style.display = 'inline-flex';
            btnAddToCart.disabled = false;
        }
        if (btnBuyNow) btnBuyNow.style.display = 'inline-flex';
        if (qtyControl) qtyControl.style.display = 'flex';
        if (btnNotify) btnNotify.style.display = 'none';
    }

    // Khuyến mãi đi kèm
    const promoEl = document.getElementById('modalPromotion');
    if (promoEl) {
        promoEl.textContent = `Ưu đãi: ${currentModalBook.promotion}`;
    }

    const qtyInput = document.getElementById('modalQty') || document.getElementById('modalQuantity');
    if (qtyInput) qtyInput.value = 1;

    const modal = document.getElementById('quickViewModal');
    if (modal) modal.classList.add('active');
}

function closeQuickView() {
    const modal = document.getElementById('quickViewModal');
    if (modal) modal.classList.remove('active');
}

function initModalListeners() {
    const modal = document.getElementById('quickViewModal');
    if (modal) {
        modal.addEventListener('click', (e) => {
            if (e.target === modal) {
                closeQuickView();
            }
        });
    }
    document.addEventListener('keydown', (e) => {
        if (e.key === 'Escape') {
            closeQuickView();
        }
    });
}

function changeModalQty(delta) {
    const input = document.getElementById('modalQty') || document.getElementById('modalQuantity');
    if (!input || !currentModalBook) return;
    let val = parseInt(input.value) || 1;
    const maxStock = currentModalBook.stock > 0 ? currentModalBook.stock : 1;
    val = Math.max(1, Math.min(maxStock, val + delta));
    input.value = val;
}

function validateModalQtyInput(input) {
    if (!input || !currentModalBook) return;
    if (input.value === '') return;
    let val = parseInt(input.value);
    const maxStock = currentModalBook.stock > 0 ? currentModalBook.stock : 1;
    if (val > maxStock) {
        showStockLimitPopup(currentModalBook.title, maxStock);
        input.value = maxStock;
    }
}

function normalizeModalQtyInput(input) {
    if (!input || !currentModalBook) return;
    let val = parseInt(input.value);
    const maxStock = currentModalBook.stock > 0 ? currentModalBook.stock : 1;
    if (isNaN(val) || val < 1) {
        input.value = 1;
    } else if (val > maxStock) {
        showStockLimitPopup(currentModalBook.title, maxStock);
        input.value = maxStock;
    } else {
        input.value = val;
    }
}

function addModalBookToCart() {
    if (!isUserLoggedIn()) {
        closeQuickView();
        promptLoginRequired('thêm sách vào giỏ hàng');
        return;
    }
    if (!currentModalBook) return;
    if (currentModalBook.isOutOfStock) {
        notifyOutOfStock(currentModalBook.title);
        return;
    }
    const input = document.getElementById('modalQty') || document.getElementById('modalQuantity');
    const qty = input ? (parseInt(input.value) || 1) : 1;
    addToCart(currentModalBook.id, qty);
    closeQuickView();
}

function addModalItemToCart() {
    addModalBookToCart();
}

function buyNowFromModal() {
    if (!isUserLoggedIn()) {
        closeQuickView();
        promptLoginRequired('mua sách ngay');
        return;
    }
    if (!currentModalBook) return;
    if (currentModalBook.isOutOfStock) {
        notifyOutOfStock(currentModalBook.title);
        return;
    }
    const input = document.getElementById('modalQty') || document.getElementById('modalQuantity');
    const qty = input ? (parseInt(input.value) || 1) : 1;
    const stock = currentModalBook.stock !== undefined ? currentModalBook.stock : 999;
    if (qty > stock) {
        if (typeof showStockLimitPopup === 'function') {
            showStockLimitPopup(currentModalBook.title, stock);
        } else {
            showToast(`Số lượng sách trong kho chỉ còn ${stock} cuốn!`);
        }
        return;
    }

    const buyNowItem = {
        id: currentModalBook.id,
        code: currentModalBook.code || ('MS' + String(currentModalBook.id).padStart(3, '0')),
        title: currentModalBook.title,
        author: currentModalBook.author || 'Nhiều tác giả',
        publisher: currentModalBook.publisher || 'NXB Tri Thức',
        category: currentModalBook.category || 'Tổng hợp',
        price: currentModalBook.price || 0,
        formattedPrice: currentModalBook.formattedPrice || formatVNCurrency(currentModalBook.price || 0),
        image: currentModalBook.image || '',
        quantity: qty
    };
    sessionStorage.setItem('bookstore_buy_now', JSON.stringify(buyNowItem));
    closeQuickView();
    window.location.href = `/checkout?buyNow=true&bookId=${currentModalBook.id}&quantity=${qty}`;
}

function notifyOutOfStockFromModal() {
    if (currentModalBook) {
        notifyOutOfStock(currentModalBook.title);
        closeQuickView();
    }
}

function notifyOutOfStock(title) {
    showToast(`🔔 Đã ghi nhận! Chúng tôi sẽ thông báo cho bạn ngay khi cuốn "${title || 'này'}" có hàng trở lại.`);
}


/* ==========================================================================
   6. CHATBOT AI WIDGET (BOOKORA AI ASSISTANT - LUỒNG RẼ NHÁNH 2a.2)
   ========================================================================== */
let chatbotToggleLock = false;

function getOrCreateChatbotGuestId() {
    let gid = localStorage.getItem('bookora_chatbot_guest_id');
    if (!gid) {
        gid = 'guest_' + Date.now() + '_' + Math.random().toString(36).substring(2, 10);
        localStorage.setItem('bookora_chatbot_guest_id', gid);
    }
    return gid;
}

function getChatbotSessionCode() {
    return localStorage.getItem('bookora_chatbot_session_code') || '';
}

function setChatbotSessionCode(code) {
    if (code) {
        localStorage.setItem('bookora_chatbot_session_code', code);
    }
}

// Kiểm tra xem trang hiện tại có phải là trang đăng nhập, đăng ký, quên mật khẩu hoặc quản trị hay không
function isAuthOrAdminPage() {
    try {
        const path = (window.location.pathname || '').toLowerCase();
        if (path.includes('login') || 
            path.includes('register') || 
            path.includes('forgot-password') || 
            path.startsWith('/admin') ||
            path.includes('/admin/')) {
            return true;
        }
        if (typeof document !== 'undefined' && document.body) {
            if (document.body.classList.contains('login-page-wrapper') ||
                document.body.classList.contains('login-page') ||
                document.body.classList.contains('register-page') ||
                document.body.classList.contains('auth-page') ||
                document.body.classList.contains('admin-body')) {
                return true;
            }
            if (document.getElementById('loginContainer') ||
                document.getElementById('registerContainer') ||
                document.getElementById('forgotPasswordContainer') ||
                document.querySelector('.login-container, .register-card, .login-page-wrapper')) {
                return true;
            }
        }
    } catch (e) {}
    return false;
}

function ensureChatbotWidgetDOM() {
    if (isAuthOrAdminPage()) {
        const existingFab = document.getElementById('chatbotFab');
        if (existingFab) existingFab.remove();
        const existingWin = document.getElementById('chatbotWindow');
        if (existingWin) existingWin.remove();
        const existingBubble = document.getElementById('chatbotGreetingBubble');
        if (existingBubble) existingBubble.remove();
        return;
    }

    // 1. Kiểm tra và tự động chèn FAB nếu chưa có trong DOM
    if (!document.getElementById('chatbotFab')) {
        const fab = document.createElement('button');
        fab.type = 'button';
        fab.className = 'chatbot-fab';
        fab.id = 'chatbotFab';
        fab.title = 'Trò chuyện với Trợ lý AI Bookora';
        fab.onclick = toggleChatbot;
        fab.innerHTML = `
            <img src="images/chatbot-mascot.jpg" alt="Trợ lý AI Bookora" class="chatbot-fab-img" onerror="this.src='https://images.unsplash.com/photo-1544716278-ca5e3f4abd8c?w=100';">
            <span class="chatbot-fab-badge">AI</span>
        `;
        document.body.appendChild(fab);
    }

    // 2. Kiểm tra và tự động chèn cửa sổ Chatbot nếu chưa có trong DOM
    if (!document.getElementById('chatbotWindow')) {
        const win = document.createElement('div');
        win.className = 'chatbot-window';
        win.id = 'chatbotWindow';
        win.innerHTML = `
            <div class="chatbot-header">
                <div class="chatbot-header-info">
                    <div class="chatbot-avatar">
                        <i class="fas fa-brain"></i>
                    </div>
                    <div class="chatbot-title">
                        <h4>Bookora AI Assistant</h4>
                        <span>Trợ lý tư vấn sách 24/7</span>
                    </div>
                </div>
                <button type="button" class="chatbot-close-btn" onclick="closeChatbot()" title="Đóng">
                    <i class="fas fa-times"></i>
                </button>
            </div>
            <div class="chatbot-messages" id="chatbotMessages">
                <div class="chat-bubble chat-bubble-ai default-welcome-msg">
                    Xin chào quý độc giả! 👋 Tôi là <strong>Bookora AI Assistant</strong>. Tôi có thể giúp bạn tìm kiếm sách theo thể loại, gợi ý sách theo tác giả, kiểm tra tình trạng tồn kho hoặc tư vấn khuyến mãi hot. Bạn đang tìm cuốn sách nào?
                </div>
            </div>
            <div class="chatbot-prompts-bar">
                <span class="chat-prompt-chip" onclick="sendChatbotPrompt('Gợi ý sách văn học kinh điển')">📚 Sách Văn học</span>
                <span class="chat-prompt-chip" onclick="sendChatbotPrompt('Tìm sách lập trình công nghệ')">💻 Sách Công nghệ</span>
                <span class="chat-prompt-chip" onclick="sendChatbotPrompt('Sách tư duy tài chính kinh tế')">📈 Sách Kinh tế</span>
                <span class="chat-prompt-chip" onclick="sendChatbotPrompt('Các chương trình khuyến mãi hiện có')">🎁 Khuyến mãi</span>
                <span class="chat-prompt-chip" onclick="sendChatbotPrompt('Kiểm tra sách nào đang hết hàng?')">📦 Tồn kho</span>
            </div>
            <div class="chatbot-input-wrap">
                <input type="text" id="chatbotInput" class="chatbot-input" placeholder="Hỏi AI về sách, tác giả, giá tiền..." onkeydown="if(event.key==='Enter') sendChatbotMessage()">
                <button type="button" class="btn-chatbot-send" id="btnChatbotSend" onclick="sendChatbotMessage()" title="Gửi tin nhắn">
                    <i class="fas fa-paper-plane"></i>
                </button>
            </div>
        `;
        document.body.appendChild(win);
    }

    // 3. Tự động chèn bong bóng gợi ý lời chào chủ động nếu chưa có trong DOM
    ensureChatbotGreetingDOM();
}

// ==================== BONG BÓNG LỜI CHÀO CHỦ ĐỘNG TỪ BOOKORA AI ====================
let chatbotGreetingTimer = null;
let chatbotGreetingAutoHideTimer = null;
window.chatbotGreetingManuallyDismissed = false;

function ensureChatbotGreetingDOM() {
    if (isAuthOrAdminPage()) {
        const existingBubble = document.getElementById('chatbotGreetingBubble');
        if (existingBubble) existingBubble.remove();
        return;
    }
    let bubble = document.getElementById('chatbotGreetingBubble');
    if (!bubble) {
        bubble = document.createElement('div');
        bubble.className = 'chatbot-greeting-bubble';
        bubble.id = 'chatbotGreetingBubble';
        bubble.setAttribute('role', 'dialog');
        bubble.setAttribute('aria-label', 'Lời chào từ Trợ lý AI Bookora');
        bubble.innerHTML = `
            <button type="button" class="chatbot-greeting-close" id="chatbotGreetingClose" title="Tắt lời chào này (Esc)" aria-label="Đóng lời chào">
                <i class="fas fa-times"></i>
            </button>
            <div class="chatbot-greeting-content" id="chatbotGreetingContent">
                <div class="chatbot-greeting-header">
                    <span class="chatbot-greeting-badge"><i class="fas fa-robot"></i> Bookora AI</span>
                    <span class="chatbot-greeting-wave">👋</span>
                </div>
                <div class="chatbot-greeting-title">
                    Xin chào! Bạn đang tìm một cuốn sách phù hợp hay cần tư vấn chọn sách? Mình có thể giúp bạn nhé!
                </div>
                <div class="chatbot-greeting-sub">
                    <i class="fas fa-sparkles"></i> Hỏi mình về sách, tác giả, thể loại hoặc tìm cuốn sách phù hợp với sở thích của bạn.
                </div>
                <div class="chatbot-greeting-action">
                    <span class="chatbot-greeting-btn"><i class="fas fa-comment-dots"></i> Trò chuyện ngay</span>
                    <button type="button" class="chatbot-greeting-dismiss-btn" id="chatbotGreetingDismissBtn" title="Tắt thông báo lời chào">
                        <i class="fas fa-times"></i> Tắt thông báo
                    </button>
                </div>
            </div>
            <div class="chatbot-greeting-arrow"></div>
        `;
        document.body.appendChild(bubble);
    }

    if (!bubble.dataset.eventsBound) {
        bubble.dataset.eventsBound = 'true';

        // Xử lý sự kiện tắt thông báo (nút X góc trên hoặc nút Tắt thông báo ở dưới)
        const handleDismiss = function(e) {
            if (e) {
                e.preventDefault();
                e.stopPropagation();
            }
            dismissChatbotGreeting('dismissed_by_user');
        };

        const closeBtn = bubble.querySelector('#chatbotGreetingClose');
        if (closeBtn) {
            closeBtn.addEventListener('click', handleDismiss);
        }

        const dismissBtn = bubble.querySelector('#chatbotGreetingDismissBtn');
        if (dismissBtn) {
            dismissBtn.addEventListener('click', handleDismiss);
        }

        // Sự kiện click vào nội dung bong bóng -> Mở Chatbot AI (ngoại trừ click vào nút tắt)
        const content = bubble.querySelector('#chatbotGreetingContent');
        if (content) {
            content.addEventListener('click', function(e) {
                if (e.target.closest('#chatbotGreetingDismissBtn') || e.target.closest('#chatbotGreetingClose')) {
                    return;
                }
                e.preventDefault();
                e.stopPropagation();
                dismissChatbotGreeting('opened_from_bubble');
                openChatbot();
            });
        }

        // Tạm dừng tự động ẩn khi người dùng rê chuột vào đọc
        bubble.addEventListener('mouseenter', function() {
            if (chatbotGreetingAutoHideTimer) {
                clearTimeout(chatbotGreetingAutoHideTimer);
                chatbotGreetingAutoHideTimer = null;
            }
        });

        // Khi người dùng rời chuột, tiếp tục hiển thị thêm 15 giây rồi mới tự ẩn nhẹ nhàng
        bubble.addEventListener('mouseleave', function() {
            if (bubble.classList.contains('show') && !window.chatbotGreetingManuallyDismissed) {
                clearTimeout(chatbotGreetingAutoHideTimer);
                chatbotGreetingAutoHideTimer = setTimeout(() => {
                    hideChatbotGreeting(false);
                }, 15000);
            }
        });

        // Hỗ trợ phím Escape để tắt nhanh thông báo
        document.addEventListener('keydown', function(e) {
            if (e.key === 'Escape') {
                const b = document.getElementById('chatbotGreetingBubble');
                if (b && b.classList.contains('show')) {
                    dismissChatbotGreeting('dismissed_via_esc');
                }
            }
        });
    }
}

function showChatbotGreeting(force = false) {
    if (isAuthOrAdminPage()) return;
    const isHomePage = window.location.pathname === '/' || 
                       window.location.pathname === '/home' || 
                       window.location.pathname.endsWith('/home.html') || 
                       window.location.pathname.endsWith('/index.html') || 
                       window.location.pathname === '';

    // Trên trang chủ, luôn cho phép hiển thị lời chào trừ khi người dùng vừa bấm tắt trong lượt xem này
    if (isHomePage) {
        try { sessionStorage.removeItem('bookora_ai_greeting_status'); } catch(e){}
    } else if (!force && sessionStorage.getItem('bookora_ai_greeting_status')) {
        return;
    }

    if (window.chatbotGreetingManuallyDismissed) {
        return;
    }

    // Không hiển thị khi cửa sổ Chatbot đang mở
    const windowEl = document.getElementById('chatbotWindow');
    if (windowEl && (windowEl.classList.contains('active') || windowEl.classList.contains('open') || windowEl.style.display === 'flex')) {
        return;
    }

    ensureChatbotGreetingDOM();
    const bubble = document.getElementById('chatbotGreetingBubble');
    if (!bubble) return;

    bubble.classList.remove('hiding');
    bubble.classList.add('show');

    // Tự động ẩn sau 30 giây để người dùng thoải mái đọc và cân nhắc (khi không tương tác)
    clearTimeout(chatbotGreetingAutoHideTimer);
    chatbotGreetingAutoHideTimer = setTimeout(() => {
        hideChatbotGreeting(false);
    }, 30000);
}

function hideChatbotGreeting(saveDismissed = false) {
    const bubble = document.getElementById('chatbotGreetingBubble');
    if (!bubble) return;

    clearTimeout(chatbotGreetingAutoHideTimer);
    chatbotGreetingAutoHideTimer = null;

    bubble.classList.add('hiding');
    setTimeout(() => {
        bubble.classList.remove('show', 'hiding');
    }, 280);

    if (saveDismissed) {
        try { sessionStorage.setItem('bookora_ai_greeting_status', 'dismissed'); } catch(e){}
    }
}

function dismissChatbotGreeting(reason = 'dismissed') {
    window.chatbotGreetingManuallyDismissed = true;
    clearTimeout(chatbotGreetingTimer);
    chatbotGreetingTimer = null;
    clearTimeout(chatbotGreetingAutoHideTimer);
    chatbotGreetingAutoHideTimer = null;
    hideChatbotGreeting(true);
}

async function loadChatbotSessionHistory() {
    const guestId = getOrCreateChatbotGuestId();
    const sessionCode = getChatbotSessionCode();
    try {
        const res = await fetch(`/api/chatbot/session?sessionCode=${encodeURIComponent(sessionCode)}&guestId=${encodeURIComponent(guestId)}`);
        if (res.ok) {
            const data = await res.json();
            if (data.sessionCode) {
                setChatbotSessionCode(data.sessionCode);
            }
            if (data.messages && data.messages.length > 0) {
                renderChatbotHistoryList(data.messages);
            }
        }
    } catch (e) {
        console.warn('[Bookora AI] Error loading session history:', e);
    }
}

function renderChatbotHistoryList(messages) {
    const container = document.getElementById('chatbotMessages');
    if (!container) return;

    // Xóa tin nhắn mặc định ban đầu nếu có lịch sử thực tế
    container.innerHTML = '';

    messages.forEach(msg => {
        const isUser = msg.sender === 'user' || msg.sender === 'KHACH_HANG';
        if (isUser) {
            appendChatBubble('user', escapeHtml(msg.content));
        } else {
            appendChatBubble('ai', msg.content);
        }
    });
    container.scrollTop = container.scrollHeight;
}

function toggleChatbot() {
    if (chatbotToggleLock) return;
    chatbotToggleLock = true;
    setTimeout(() => { chatbotToggleLock = false; }, 250);

    ensureChatbotWidgetDOM();
    const windowEl = document.getElementById('chatbotWindow');
    if (!windowEl) return;

    const isCurrentlyOpen = windowEl.classList.contains('active') || windowEl.classList.contains('open') || windowEl.style.display === 'flex';
    if (isCurrentlyOpen) {
        windowEl.classList.remove('active', 'open');
        windowEl.style.display = 'none';
        console.log('[Bookora AI] Chatbot window closed');
    } else {
        // Người dùng đã mở chatbot -> Ẩn ngay bong bóng lời chào và ghi nhớ trong phiên
        dismissChatbotGreeting('opened_via_fab');
        windowEl.classList.add('active', 'open');
        windowEl.style.display = 'flex';
        console.log('[Bookora AI] Chatbot window opened');
        const input = document.getElementById('chatbotInput');
        if (input) setTimeout(() => input.focus(), 150);
        const container = document.getElementById('chatbotMessages');
        if (container) container.scrollTop = container.scrollHeight;
    }
}

function closeChatbot() {
    // Không hiện lại bong bóng khi người dùng vừa đóng cửa sổ chatbot
    dismissChatbotGreeting('closed_window');
    const windowEl = document.getElementById('chatbotWindow');
    if (!windowEl) return;
    windowEl.classList.remove('active', 'open');
    windowEl.style.display = 'none';
    console.log('[Bookora AI] Chatbot window closed via close button');
}

function openChatbot(initialPrompt = '') {
    // Ẩn bong bóng lời chào khi mở chatbot
    dismissChatbotGreeting('opened_via_openChatbot');
    ensureChatbotWidgetDOM();
    const windowEl = document.getElementById('chatbotWindow');
    if (windowEl) {
        windowEl.classList.add('active', 'open');
        windowEl.style.display = 'flex';
    }
    const container = document.getElementById('chatbotMessages');
    if (container) container.scrollTop = container.scrollHeight;

    if (initialPrompt) {
        const input = document.getElementById('chatbotInput');
        if (input) input.value = initialPrompt;
        sendChatbotMessage();
    } else {
        const input = document.getElementById('chatbotInput');
        if (input) setTimeout(() => input.focus(), 150);
    }
}

function initChatbotWidget() {
    if (isAuthOrAdminPage()) {
        const fab = document.getElementById('chatbotFab');
        if (fab) fab.remove();
        const win = document.getElementById('chatbotWindow');
        if (win) win.remove();
        const bubble = document.getElementById('chatbotGreetingBubble');
        if (bubble) bubble.remove();
        return;
    }
    ensureChatbotWidgetDOM();
    ensureChatbotGreetingDOM();
    loadChatbotSessionHistory();
    console.log('[Bookora AI] Chatbot widget initialized successfully');

    const isHomePage = window.location.pathname === '/' || 
                       window.location.pathname === '/home' || 
                       window.location.pathname.endsWith('/home.html') || 
                       window.location.pathname.endsWith('/index.html') || 
                       window.location.pathname === '';

    if (isHomePage) {
        try { sessionStorage.removeItem('bookora_ai_greeting_status'); } catch(e){}
    }

    // Kích hoạt hiển thị bong bóng lời chào sau 2.2 giây (trên trang chủ luôn hiển thị)
    if (isHomePage || !sessionStorage.getItem('bookora_ai_greeting_status')) {
        clearTimeout(chatbotGreetingTimer);
        chatbotGreetingTimer = setTimeout(() => {
            showChatbotGreeting(isHomePage);
        }, 2200);
    }
}

// Đảm bảo widget chatbot luôn được kích hoạt kể cả khi script nạp muộn
if (typeof document !== 'undefined' && document.readyState !== 'loading') {
    setTimeout(initChatbotWidget, 150);
}

// Gán trực tiếp vào window để hỗ trợ mọi lời gọi inline onclick
window.toggleChatbot = toggleChatbot;
window.closeChatbot = closeChatbot;
window.openChatbot = openChatbot;
window.showChatbotGreeting = showChatbotGreeting;
window.hideChatbotGreeting = hideChatbotGreeting;
window.dismissChatbotGreeting = dismissChatbotGreeting;
window.sendChatbotPrompt = sendChatbotPrompt;
window.sendChatbotMessage = sendChatbotMessage;
window.toggleCartPopover = toggleCartPopover;
window.hideCartPopover = hideCartPopover;
window.showCartPopoverAuto = showCartPopoverAuto;
window.validateDetailQtyInput = validateDetailQtyInput;
window.normalizeDetailQtyInput = normalizeDetailQtyInput;
window.validateModalQtyInput = validateModalQtyInput;
window.normalizeModalQtyInput = normalizeModalQtyInput;
window.validateCartItemQtyInput = validateCartItemQtyInput;
window.onCartInputQtyChange = onCartInputQtyChange;
window.onCartInputQtyBlur = onCartInputQtyBlur;
window.addToCart = addToCart;
window.removeFromCart = removeFromCart;
window.confirmRemoveFromCart = confirmRemoveFromCart;
window.confirmExecuteCartRemove = confirmExecuteCartRemove;
window.closeCartRemoveModal = closeCartRemoveModal;
window.changeCartItemQty = changeCartItemQty;
window.proceedToCheckout = proceedToCheckout;
window.checkoutCart = checkoutCart;

function sendChatbotPrompt(promptText) {
    const input = document.getElementById('chatbotInput');
    if (input) input.value = promptText;
    sendChatbotMessage();
}

async function sendChatbotMessage() {
    const input = document.getElementById('chatbotInput');
    const messagesContainer = document.getElementById('chatbotMessages');
    const sendBtn = document.getElementById('btnChatbotSend');
    if (!input || !messagesContainer) return;

    const messageText = input.value.trim();

    // TRƯỜNG HỢP 1: Người dùng gửi câu hỏi trống hoặc không hợp lệ
    const hasAlphanumeric = /[a-zA-Z0-9À-ỹà-ỹ]/.test(messageText);
    if (!messageText || !hasAlphanumeric) {
        if (messageText) {
            appendChatBubble('user', escapeHtml(messageText));
        }
        appendChatBubble('ai', 'Vui lòng nhập câu hỏi hợp lệ');
        if (typeof showToast === 'function') {
            showToast('Vui lòng nhập câu hỏi hợp lệ', 'warning');
        }
        input.value = '';
        input.focus();
        return;
    }

    // 1. Thêm bubble tin nhắn của người dùng
    appendChatBubble('user', escapeHtml(messageText));
    input.value = '';

    // Khóa ô nhập và nút gửi trong khi chờ phản hồi AI
    input.disabled = true;
    if (sendBtn) sendBtn.disabled = true;

    // 2. Thêm bubble loading của AI (trạng thái đang xử lý)
    const loadingId = 'ai-loading-' + Date.now();
    const loadingBubble = document.createElement('div');
    loadingBubble.id = loadingId;
    loadingBubble.className = 'chat-bubble chat-bubble-ai';
    loadingBubble.innerHTML = '<span class="typing-dots" aria-label="Trợ lý AI đang trả lời"><span></span><span></span><span></span></span>';
    messagesContainer.appendChild(loadingBubble);
    messagesContainer.scrollTop = messagesContainer.scrollHeight;

    // 3. Gửi truy vấn tới backend API /api/chatbot
    try {
        const guestId = getOrCreateChatbotGuestId();
        const sessionCode = getChatbotSessionCode();

        const response = await fetch('/api/chatbot', {
            method: 'POST',
            headers: {
                'Content-Type': 'application/json; charset=UTF-8'
            },
            body: JSON.stringify({
                message: messageText,
                sessionCode: sessionCode,
                guestId: guestId
            })
        });

        const loadingEl = document.getElementById(loadingId);
        if (loadingEl) loadingEl.remove();

        if (response.ok) {
            const data = await response.json();
            if (data.sessionCode) {
                setChatbotSessionCode(data.sessionCode);
            }
            if (data.errorType === 'AI_SERVICE_ERROR') {
                appendChatBubble('ai', 'Trợ lý AI đang bận, vui lòng thử lại sau');
            } else if (data.errorType === 'INVALID_INPUT') {
                appendChatBubble('ai', data.message || 'Vui lòng nhập câu hỏi hợp lệ');
            } else {
                renderChatbotResponse(data);
            }
        } else {
            const errData = await response.json().catch(() => null);
            if (errData && errData.errorType === 'INVALID_INPUT') {
                appendChatBubble('ai', errData.message || 'Vui lòng nhập câu hỏi hợp lệ');
            } else {
                appendChatBubble('ai', 'Trợ lý AI đang bận, vui lòng thử lại sau');
            }
        }
    } catch (err) {
        console.error('[Bookora AI] Request error:', err);
        const loadingEl = document.getElementById(loadingId);
        if (loadingEl) loadingEl.remove();
        appendChatBubble('ai', 'Trợ lý AI đang bận, vui lòng thử lại sau');
    } finally {
        input.disabled = false;
        if (sendBtn) sendBtn.disabled = false;
        input.focus();
        messagesContainer.scrollTop = messagesContainer.scrollHeight;
    }
}

function formatChatMarkdown(text) {
    if (!text) return '';
    let processed = text;
    if (!processed.includes('<') && !processed.includes('>')) {
        processed = escapeHtml(processed);
    }
    
    // Bold: **text**
    processed = processed.replace(/\*\*(.*?)\*\*/g, '<strong>$1</strong>');
    
    // Split into lines
    const lines = processed.split('\n');
    let out = [];
    let inList = false;

    for (let line of lines) {
        let trimmed = line.trim();
        if (!trimmed) {
            if (inList) {
                inList = false;
                out.push('</ul>');
            }
            continue;
        }

        if (trimmed.startsWith('- ') || trimmed.startsWith('* ') || trimmed.startsWith('• ')) {
            let itemContent = trimmed.replace(/^[-*•]\s+/, '');
            if (!inList) {
                inList = true;
                out.push('<ul class="chat-bullet-list">');
            }
            out.push(`<li>${itemContent}</li>`);
        } else {
            if (inList) {
                inList = false;
                out.push('</ul>');
            }
            out.push(`<p class="chat-p">${trimmed}</p>`);
        }
    }
    if (inList) {
        out.push('</ul>');
    }

    return out.join('');
}

function appendChatBubble(sender, textContent) {
    const messagesContainer = document.getElementById('chatbotMessages');
    if (!messagesContainer) return;

    const bubble = document.createElement('div');
    bubble.className = `chat-bubble chat-bubble-${sender}`;
    if (sender === 'ai') {
        bubble.innerHTML = formatChatMarkdown(textContent);
    } else {
        bubble.innerHTML = textContent;
    }
    messagesContainer.appendChild(bubble);
    messagesContainer.scrollTop = messagesContainer.scrollHeight;
}

function renderChatbotResponse(data) {
    const messagesContainer = document.getElementById('chatbotMessages');
    if (!messagesContainer) return;

    // 1. Tin nhắn trả lời dạng bubble văn bản
    const replyText = data.reply || 'Dưới đây là một số tựa sách gợi ý phù hợp dành cho bạn:';
    appendChatBubble('ai', replyText);

    // 2. Khối thẻ sách gợi ý - Chiếm đúng 2/3 chiều ngang khung Chatbot AI
    const recList = data.recommendations || data.books || [];
    if (recList.length > 0) {
        const recWrap = document.createElement('div');
        recWrap.className = 'chat-recommendations';
        recWrap.innerHTML = recList.map(book => `
            <div class="chat-rec-item" onclick="goToBookDetail(${book.id})" title="Nhấp để xem chi tiết ${escapeHtml(book.title)}">
                <img src="${book.image}" alt="${escapeHtml(book.title)}" class="chat-rec-img" onerror="this.src='https://images.unsplash.com/photo-1544947950-fa07a98d237f?w=100';">
                <div class="chat-rec-meta">
                    <strong class="chat-rec-title">${escapeHtml(book.title)}</strong>
                    <span class="chat-rec-author"><i class="fas fa-feather-alt"></i> ${escapeHtml(book.author)}</span>
                    <div class="chat-rec-price-row">
                        <span class="chat-rec-price">${book.formattedPrice}</span>
                        ${book.isOutOfStock 
                            ? `<span class="badge-tag badge-out-of-stock" style="font-size:9px; padding:1px 5px;"><i class="fas fa-circle-exclamation"></i> Hết hàng</span>` 
                            : `<span class="badge-tag badge-in-stock" style="font-size:9px; padding:1px 5px;"><i class="fas fa-check"></i> Còn hàng</span>`}
                    </div>
                </div>
            </div>
        `).join('');
        messagesContainer.appendChild(recWrap);
        messagesContainer.scrollTop = messagesContainer.scrollHeight;
    }
}

function renderChatbotFallback(messageText) {
    appendChatBubble('ai', 'Trợ lý AI đang bận, vui lòng thử lại sau');
}

/* ==========================================================================
   7. SHOPPING CART LOGIC & POPOVER (CHUẨN ẢNH MẪU 1)
   ========================================================================== */
let cartPopoverTimer = null;

function initCartPopoverListeners() {
    // Đóng popover khi nhấp chuột ra ngoài
    document.addEventListener('click', (e) => {
        const popover = document.getElementById('cartPopover');
        const toggleBtn = document.getElementById('btnCartToggle');
        if (popover && popover.classList.contains('show')) {
            if (!popover.contains(e.target) && (!toggleBtn || !toggleBtn.contains(e.target))) {
                hideCartPopover();
            }
        }
    });

    // Cập nhật vị trí caret khi thay đổi kích thước cửa sổ
    window.addEventListener('resize', () => {
        const popover = document.getElementById('cartPopover');
        if (popover && popover.classList.contains('show')) {
            adjustCartPopoverCaret();
        }
    });
}

function adjustCartPopoverCaret() {
    const popover = document.getElementById('cartPopover');
    const btn = document.getElementById('btnCartToggle');
    if (!popover || !btn) return;

    requestAnimationFrame(() => {
        const btnRect = btn.getBoundingClientRect();
        const popRect = popover.getBoundingClientRect();
        const caret = popover.querySelector('.cart-popover-caret');
        if (caret && popRect.width > 0) {
            const caretLeft = (btnRect.left + btnRect.width / 2) - popRect.left - 8;
            caret.style.left = `${Math.max(14, Math.min(popRect.width - 24, caretLeft))}px`;
            caret.style.right = 'auto';
        }
    });
}

function toggleCartPopover(event) {
    if (event) {
        event.stopPropagation();
        event.preventDefault();
    }
    const popover = document.getElementById('cartPopover');
    if (!popover) {
        // Fallback mở trang giỏ hàng
        window.location.href = 'cart';
        return;
    }

    if (popover.classList.contains('show')) {
        hideCartPopover();
    } else {
        showCartPopover();
    }
}

function showCartPopover() {
    clearTimeout(cartPopoverTimer);
    const wishlistPop = document.getElementById('wishlistPopover');
    if (wishlistPop) wishlistPop.classList.remove('show');
    const popover = document.getElementById('cartPopover');
    if (popover) {
        renderCartPopoverItems();
        popover.classList.add('show');
        adjustCartPopoverCaret();
    }
}

function showCartPopoverAuto() {
    showCartPopover();
    clearTimeout(cartPopoverTimer);
    // Tự động đóng sau 5.5 giây nếu người dùng không tương tác
    cartPopoverTimer = setTimeout(() => {
        hideCartPopover();
    }, 5500);
}

function hideCartPopover() {
    clearTimeout(cartPopoverTimer);
    const popover = document.getElementById('cartPopover');
    if (popover) {
        popover.classList.remove('show');
    }
}

async function addToCart(bookId, quantity = 1) {
    if (!isUserLoggedIn()) {
        promptLoginRequired('thêm sách vào giỏ hàng');
        return;
    }
    if (!bookId) return;
    bookId = Number(bookId);
    quantity = Math.max(1, parseInt(quantity) || 1);

    const card = document.querySelector(`.book-card[data-id="${bookId}"]`);
    const detailCol = document.querySelector(`.detail-info-column[data-id="${bookId}"], .detail-info-column`);
    const relatedCard = document.querySelector(`.related-book-card[onclick*="id=${bookId}"]`);

    let code = '';
    let title = '';
    let author = '';
    let publisher = 'NXB Tri Thức';
    let category = 'Tổng hợp';
    let price = 0;
    let formattedPrice = '';
    let image = 'https://images.unsplash.com/photo-1544947950-fa07a98d237f?w=500';

    if (card) {
        const isOutOfStock = card.classList.contains('is-out-of-stock') || 
                             card.getAttribute('data-is-out-of-stock') === 'true' || 
                             card.getAttribute('data-out-of-stock') === 'true';
        if (isOutOfStock) {
            notifyOutOfStock(card.getAttribute('data-title') || 'Sách');
            return;
        }

        code = card.getAttribute('data-code') || ('MS' + String(bookId).padStart(3, '0'));
        title = card.getAttribute('data-title') || 'Sách Bookora';
        author = card.getAttribute('data-author') || 'Nhiều tác giả';
        publisher = card.getAttribute('data-publisher') || 'NXB Tri Thức';
        category = card.getAttribute('data-category') || 'Tổng hợp';
        price = parseFloat(card.getAttribute('data-price')) || 0;
        formattedPrice = card.getAttribute('data-formatted-price') || formatVNCurrency(price);
        image = card.getAttribute('data-image') || (card.querySelector('img') ? card.querySelector('img').src : image);
    } else if (currentModalBook && currentModalBook.id === bookId) {
        if (currentModalBook.isOutOfStock) {
            notifyOutOfStock(currentModalBook.title);
            return;
        }
        code = currentModalBook.code || ('MS' + String(bookId).padStart(3, '0'));
        title = currentModalBook.title;
        author = currentModalBook.author || 'Nhiều tác giả';
        publisher = currentModalBook.publisher || 'NXB Tri Thức';
        category = currentModalBook.category || 'Tổng hợp';
        price = currentModalBook.price || 0;
        formattedPrice = currentModalBook.formattedPrice || formatVNCurrency(price);
        image = currentModalBook.image || image;
    } else if (detailCol && (detailCol.getAttribute('data-id') == bookId || !card)) {
        const stockVal = parseInt(detailCol.getAttribute('data-stock')) || 0;
        if (stockVal <= 0 && detailCol.getAttribute('data-stock') !== null) {
            notifyOutOfStock(detailCol.getAttribute('data-title') || 'Sách');
            return;
        }
        title = detailCol.getAttribute('data-title') || (document.querySelector('.product-detail-title') ? document.querySelector('.product-detail-title').textContent.trim() : 'Sách');
        price = parseFloat(detailCol.getAttribute('data-price')) || 0;
        formattedPrice = formatVNCurrency(price);
        image = detailCol.getAttribute('data-image') || (document.getElementById('detailBookImage') ? document.getElementById('detailBookImage').src : image);
        const isbnEl = document.querySelector('.product-isbn');
        code = isbnEl ? isbnEl.textContent.replace('ISBN:', '').trim() : ('MS' + String(bookId).padStart(3, '0'));
        const pubEl = document.querySelector('.publisher-text, .publisher-brand-badge span');
        publisher = pubEl ? pubEl.textContent.trim() : 'NXB Tri Thức';
        const bcEl = document.querySelector('.breadcrumb-inner a:nth-child(3)');
        category = bcEl ? bcEl.textContent.trim() : 'Tổng hợp';
    } else if (relatedCard) {
        const titleEl = relatedCard.querySelector('.related-book-title');
        title = titleEl ? titleEl.textContent.trim() : 'Sách liên quan';
        const priceEl = relatedCard.querySelector('.related-price-red');
        const priceStr = priceEl ? priceEl.textContent.replace(/[^0-9]/g, '') : '0';
        price = parseFloat(priceStr) || 0;
        formattedPrice = priceEl ? priceEl.textContent.trim() : formatVNCurrency(price);
        const imgEl = relatedCard.querySelector('.related-cover-img');
        image = imgEl ? imgEl.getAttribute('src') : image;
    } else {
        try {
            const res = await fetch(`/api/books?q=`);
            if (res.ok) {
                const list = await res.json();
                const found = list.find(b => b.id === bookId);
                if (found) {
                    if (found.isOutOfStock) {
                        notifyOutOfStock(found.title);
                        return;
                    }
                    code = found.code;
                    title = found.title;
                    author = found.author;
                    publisher = found.publisher;
                    category = found.category;
                    price = found.price;
                    formattedPrice = found.formattedPrice || formatVNCurrency(price);
                    image = found.image;
                }
            }
        } catch (e) {
            console.error(e);
        }
        if (!title) {
            title = 'Sách #' + bookId;
            formattedPrice = formatVNCurrency(price);
        }
    }

    const stock = await getBookStock(bookId);
    const existingIndex = cart.findIndex(item => item.id == bookId);
    const currentQtyInCart = existingIndex > -1 ? (parseInt(cart[existingIndex].quantity) || 0) : 0;

    if (currentQtyInCart + quantity > stock) {
        showStockLimitPopup(title, stock);
        if (existingIndex > -1 && currentQtyInCart < stock) {
            cart[existingIndex].quantity = stock;
            cart[existingIndex].stock = stock;
            saveCart();
            updateCartUI();
        }
        return;
    }

    if (existingIndex > -1) {
        cart[existingIndex].quantity += quantity;
        cart[existingIndex].stock = stock;
        if (!cart[existingIndex].code && code) cart[existingIndex].code = code;
        if (!cart[existingIndex].publisher && publisher) cart[existingIndex].publisher = publisher;
        if (!cart[existingIndex].category && category) cart[existingIndex].category = category;
        if (!cart[existingIndex].author && author) cart[existingIndex].author = author;
        if (price > 0 && (!cart[existingIndex].price || cart[existingIndex].price === 0)) cart[existingIndex].price = price;
        if (image && (!cart[existingIndex].image || cart[existingIndex].image.includes('placeholder'))) cart[existingIndex].image = image;
    } else {
        cart.push({
            id: bookId,
            code: code,
            title: title,
            author: author,
            publisher: publisher,
            category: category,
            price: price,
            formattedPrice: formattedPrice,
            image: image,
            quantity: quantity,
            stock: stock
        });
    }

    saveCart();
    updateCartUI();
    showToast(`Đã thêm "${title}" vào giỏ hàng!`);

    // Hiệu ứng nảy số badge
    const badge = document.getElementById('cartBadge');
    if (badge) {
        badge.classList.add('bump');
        setTimeout(() => badge.classList.remove('bump'), 300);
    }

    // Hiển thị Cart Popover chuẩn mẫu hình 1
    showCartPopoverAuto();
}

function saveCart() {
    if (!isUserLoggedIn()) return;
    const user = getActiveUsername();
    localStorage.setItem(getCartStorageKey(user), JSON.stringify(cart));
    if (user !== 'guest') {
        clearTimeout(syncCartTimer);
        syncCartTimer = setTimeout(() => {
            syncCartToBackend(cart);
        }, 300);
    }
}

function updateCartUI() {
    const cartWrapper = document.getElementById('cartDropdownWrapper');
    if (cartWrapper) {
        cartWrapper.style.display = '';
    }

    const badge = document.getElementById('cartBadge');
    // Hiển thị số lượng đầu sản phẩm khác nhau trong giỏ (số mục sản phẩm, cart.length)
    const productCount = isUserLoggedIn() ? cart.length : 0;
    if (badge) {
        badge.textContent = productCount;
        badge.style.display = productCount > 0 ? 'flex' : 'none';
    }

    // Render Mini Cart Popover (Hình 1)
    renderCartPopoverItems();

    // Render Full Cart Page (Hình 2) nếu đang ở trang /cart
    renderCartPageUI();

    // Đồng thời cập nhật Drawer cũ nếu có
    renderCartDrawerItems();
}

function renderCartPopoverItems() {
    const container = document.getElementById('cartPopoverItems');
    const totalVal = document.getElementById('cartPopoverTotal');
    if (!container || !totalVal) return;

    if (cart.length === 0) {
        container.innerHTML = `
            <div class="cart-popover-empty">
                <i class="fas fa-bag-shopping"></i>
                <p>Giỏ hàng của bạn đang trống</p>
                ${!isUserLoggedIn() 
                    ? '<div style="margin-top: 8px; font-size: 13px; color: #64748b;"><a href="login" style="color: #e05828; font-weight: 700;">Đăng nhập</a> để xem giỏ hàng của bạn</div>' 
                    : ''}
            </div>
        `;
        totalVal.textContent = '0đ';
        return;
    }

    let total = 0;
    container.innerHTML = cart.map(item => {
        const itemTotal = (item.price || 0) * (item.quantity || 1);
        total += itemTotal;
        const metaParts = [];
        if (item.publisher) metaParts.push(item.publisher);
        if (item.author) metaParts.push(item.author);
        if (item.category) metaParts.push(item.category);
        const metaText = metaParts.join(' / ') || 'NXB Tri Thức / Sách chọn lọc';

        return `
            <div class="cart-popover-item">
                <img src="${item.image}" alt="${escapeHtml(item.title)}" class="cart-popover-img" onerror="this.src='https://images.unsplash.com/photo-1544947950-fa07a98d237f?w=100';">
                <div class="cart-popover-info">
                    <div class="cart-popover-top-row">
                        <h4 class="cart-popover-title" style="cursor: pointer;" onclick="goToBookDetail(${item.id})">${escapeHtml(item.title)}</h4>
                        <button type="button" class="btn-popover-remove" onclick="removeFromCart(${item.id})" title="Xóa">✕</button>
                    </div>
                    <div class="cart-popover-meta">${escapeHtml(metaText)}</div>
                    <div class="cart-popover-bottom-row">
                        <span class="cart-popover-qty-box">${item.quantity}</span>
                        <span class="cart-popover-price">${formatVNCurrency(itemTotal)}</span>
                    </div>
                </div>
            </div>
        `;
    }).join('');

    totalVal.textContent = formatVNCurrency(total);
}

let pendingRemoveBookId = null;
let pendingQtyInput = null;

function removeFromCart(bookId) {
    confirmRemoveFromCart(bookId);
}

function confirmRemoveFromCart(bookId, inputElement = null) {
    const item = cart.find(i => i.id == bookId);
    if (!item) return;

    pendingRemoveBookId = bookId;
    pendingQtyInput = inputElement;

    showCartRemoveModal(item);
}

function showCartRemoveModal(item) {
    let backdrop = document.getElementById('cartRemoveModalBackdrop');
    if (!backdrop) {
        backdrop = document.createElement('div');
        backdrop.id = 'cartRemoveModalBackdrop';
        backdrop.className = 'cart-remove-modal-backdrop';
        backdrop.innerHTML = `
            <div class="cart-remove-modal" role="dialog" aria-modal="true" aria-labelledby="cartRemoveModalTitle">
                <button type="button" class="cart-remove-modal-close" onclick="closeCartRemoveModal()" title="Đóng">&times;</button>
                <div class="cart-remove-icon-wrap">
                    <i class="fas fa-trash-can"></i>
                </div>
                <h3 class="cart-remove-title" id="cartRemoveModalTitle">Xác nhận xóa sản phẩm</h3>
                <p class="cart-remove-msg" id="cartRemoveModalMsg"></p>
                <div class="cart-remove-book-preview" id="cartRemoveBookPreview">
                    <img id="cartRemoveBookImg" src="" alt="Bìa sách" class="cart-remove-book-img">
                    <div class="cart-remove-book-info">
                        <h5 id="cartRemoveBookTitle"></h5>
                        <span id="cartRemoveBookPrice"></span>
                    </div>
                </div>
                <div class="cart-remove-actions">
                    <button type="button" class="btn-cart-remove-cancel" onclick="closeCartRemoveModal()">
                        <i class="fas fa-xmark"></i> Hủy thao tác
                    </button>
                    <button type="button" class="btn-cart-remove-confirm" onclick="confirmExecuteCartRemove()">
                        <i class="fas fa-trash-can"></i> Xác nhận xóa
                    </button>
                </div>
            </div>
        `;
        document.body.appendChild(backdrop);
        backdrop.addEventListener('click', (e) => {
            if (e.target === backdrop) closeCartRemoveModal();
        });
        document.addEventListener('keydown', (e) => {
            if (e.key === 'Escape' && backdrop.style.display !== 'none') closeCartRemoveModal();
        });
    }

    const titleEl = document.getElementById('cartRemoveBookTitle');
    const priceEl = document.getElementById('cartRemoveBookPrice');
    const imgEl = document.getElementById('cartRemoveBookImg');
    const msgEl = document.getElementById('cartRemoveModalMsg');

    if (titleEl) titleEl.textContent = item.title || 'Sách';
    if (priceEl) priceEl.textContent = formatVNCurrency(item.price || 0) + (item.quantity > 1 ? ` (Số lượng: ${item.quantity})` : '');
    if (imgEl) {
        imgEl.src = item.image || 'https://images.unsplash.com/photo-1544947950-fa07a98d237f?w=100';
        imgEl.alt = item.title || 'Sách';
    }
    if (msgEl) {
        msgEl.innerHTML = `Bạn có chắc chắn muốn xóa cuốn sách <strong>"${escapeHtml(item.title)}"</strong> khỏi giỏ hàng không?`;
    }

    backdrop.style.display = 'flex';
}

function confirmExecuteCartRemove() {
    if (!pendingRemoveBookId) {
        closeCartRemoveModal();
        return;
    }
    const bookId = pendingRemoveBookId;
    const item = cart.find(i => i.id == bookId);
    const title = item ? item.title : 'Sách';

    cart = cart.filter(i => i.id != bookId);
    saveCart();
    updateCartUI();
    closeCartRemoveModal();
    showToast(`Đã xóa "${title}" khỏi giỏ hàng.`);
}

function closeCartRemoveModal() {
    const backdrop = document.getElementById('cartRemoveModalBackdrop');
    if (backdrop) {
        backdrop.style.display = 'none';
    }
    if (pendingRemoveBookId && pendingQtyInput) {
        const item = cart.find(i => i.id == pendingRemoveBookId);
        if (item) {
            pendingQtyInput.value = item.quantity || 1;
        }
    }
    pendingRemoveBookId = null;
    pendingQtyInput = null;
}

function proceedToCheckout() {
    if (!isUserLoggedIn()) {
        promptLoginRequired('thanh toán đơn hàng');
        return;
    }
    if (!cart || cart.length === 0) {
        showToast('Giỏ hàng trống! Hãy chọn ít nhất một cuốn sách để đặt hàng.');
        return;
    }
    window.location.href = 'checkout';
}

function checkoutCart() {
    proceedToCheckout();
}

/* ==========================================================================
   8. FULL CART PAGE LOGIC (CHUẨN ẢNH MẪU 2)
   ========================================================================== */
function initCartPage() {
    const pageContainer = document.getElementById('cartPageContainer');
    if (!pageContainer) return;

    // Phục hồi ghi chú đơn hàng nếu đã lưu
    const noteEl = document.getElementById('cartOrderNote');
    if (noteEl) {
        const savedNote = localStorage.getItem(getOrderNoteStorageKey()) || '';
        noteEl.value = savedNote;
        noteEl.addEventListener('input', (e) => {
            localStorage.setItem(getOrderNoteStorageKey(), e.target.value);
        });
    }

    fetchAllBooksStock().then(() => {
        clampCartQuantitiesToStock();
        renderCartPageUI();
    });

    renderCartPageUI();
}

function renderCartPageUI() {
    const pageContainer = document.getElementById('cartPageContainer');
    if (!pageContainer) return;

    const subtitleCount = document.getElementById('cartCountSubtitle');
    const tableBody = document.getElementById('cartTableBody');
    const grandTotal = document.getElementById('cartPageGrandTotal');
    const tableWrapper = document.getElementById('cartTableWrapper');
    const bottomGrid = document.getElementById('cartBottomGrid');
    const emptyView = document.getElementById('cartEmptyView');

    clampCartQuantitiesToStock();

    const productCount = cart.length;
    const totalPrice = cart.reduce((sum, item) => sum + ((item.price || 0) * (item.quantity || 1)), 0);

    if (subtitleCount) {
        subtitleCount.textContent = productCount;
    }

    if (cart.length === 0) {
        if (tableWrapper) tableWrapper.style.display = 'none';
        if (bottomGrid) bottomGrid.style.display = 'none';
        if (emptyView) emptyView.style.display = 'block';
        return;
    }

    if (tableWrapper) tableWrapper.style.display = 'block';
    if (bottomGrid) bottomGrid.style.display = 'grid';
    if (emptyView) emptyView.style.display = 'none';

    if (tableBody) {
        tableBody.innerHTML = cart.map(item => {
            const itemTotal = (item.price || 0) * (item.quantity || 1);
            return `
                <tr>
                    <td class="col-product-cell">
                        <div class="cart-prod-flex">
                            <img src="${item.image}" alt="${escapeHtml(item.title)}" class="cart-prod-img" onerror="this.src='https://images.unsplash.com/photo-1544947950-fa07a98d237f?w=100';">
                            <div class="cart-prod-title" style="cursor: pointer;" onclick="goToBookDetail(${item.id})">${escapeHtml(item.title)}</div>
                        </div>
                    </td>
                    <td class="cart-cell-price">${formatVNCurrency(item.price)}</td>
                    <td class="cart-cell-qty">
                        <div class="cart-stepper">
                            <button type="button" class="btn-stepper" onclick="changeCartItemQty(${item.id}, -1)" title="Giảm số lượng">-</button>
                            <input type="number" class="stepper-val" value="${item.quantity}" min="1" 
                                   oninput="validateCartItemQtyInput(${item.id}, this)"
                                   onchange="onCartInputQtyChange(${item.id}, this)"
                                   onblur="onCartInputQtyBlur(${item.id}, this)"
                                   onkeydown="if(event.key==='Enter'){this.blur();}" 
                                   title="Nhập số lượng từ bàn phím">
                            <button type="button" class="btn-stepper" onclick="changeCartItemQty(${item.id}, 1)" title="Tăng số lượng">+</button>
                        </div>
                    </td>
                    <td class="cart-cell-total">${formatVNCurrency(itemTotal)}</td>
                    <td class="cart-cell-action">
                        <button type="button" class="btn-cart-remove-row" onclick="removeFromCart(${item.id})" title="Xóa">✕</button>
                    </td>
                </tr>
            `;
        }).join('');
    }

    if (grandTotal) {
        grandTotal.textContent = formatVNCurrency(totalPrice);
    }
}

async function changeCartItemQty(bookId, delta) {
    const item = cart.find(i => i.id == bookId);
    if (!item) return;

    const currentQty = parseInt(item.quantity) || 1;
    const newQty = currentQty + delta;
    if (newQty <= 0) {
        confirmRemoveFromCart(bookId);
        return;
    }

    if (delta > 0) {
        const stock = await getBookStock(bookId, item);
        item.stock = stock;
        if (newQty > stock) {
            showStockLimitPopup(item.title, stock);
            return; // KHÔNG CHO PHÉP TĂNG!
        }
    }

    item.quantity = newQty;
    saveCart();
    updateCartUI();
}

// Cập nhật số lượng sách bằng bàn phím trong Giỏ hàng
async function validateCartItemQtyInput(bookId, input) {
    if (!input) return;
    if (input.value === '') return;
    let val = parseInt(input.value);
    if (isNaN(val) || val < 1) return;
    const item = cart.find(i => i.id == bookId);
    if (!item) return;
    const stock = await getBookStock(bookId, item);
    item.stock = stock;
    if (val > stock) {
        showStockLimitPopup(item.title, stock);
        input.value = stock;
    }
}

async function onCartInputQtyChange(bookId, input) {
    const item = cart.find(i => i.id == bookId);
    if (!item || !input) return;
    let val = parseInt(input.value);
    if (isNaN(val) || val <= 0) {
        confirmRemoveFromCart(bookId, input);
        return;
    }
    const stock = await getBookStock(bookId, item);
    item.stock = stock;
    if (val > stock) {
        showStockLimitPopup(item.title, stock);
        val = stock;
        input.value = stock;
    }
    item.quantity = val;
    saveCart();
    updateCartUI();
}

function onCartInputQtyBlur(bookId, input) {
    if (!input) return;
    if (input.value === '' || parseInt(input.value) <= 0) {
        onCartInputQtyChange(bookId, input);
    }
}

// Điều chỉnh số lượng sách trên trang chi tiết
async function adjustDetailQty(delta) {
    const input = document.getElementById('detailQuantityInput');
    if (!input) return;
    let current = parseInt(input.value) || 1;
    const infoCol = document.querySelector('.detail-info-column');
    const bookId = infoCol ? parseInt(infoCol.getAttribute('data-id')) : 0;
    let max = 999;
    if (bookId) {
        max = await getBookStock(bookId);
    } else if (input.getAttribute('max')) {
        max = parseInt(input.getAttribute('max')) || 999;
    }

    let next = current + delta;
    if (next < 1) next = 1;
    if (next > max) {
        const title = infoCol ? (infoCol.getAttribute('data-title') || 'Sách') : 'Sách';
        showStockLimitPopup(title, max);
        input.value = max;
        return;
    }
    input.value = next;
}

// Kiểm tra và chuẩn hóa khi nhập số lượng từ bàn phím trên Trang Chi Tiết Sách
async function validateDetailQtyInput(input) {
    if (!input) return;
    if (input.value === '') return;
    let val = parseInt(input.value);
    if (isNaN(val) || val < 1) return;
    const infoCol = document.querySelector('.detail-info-column');
    const bookId = infoCol ? parseInt(infoCol.getAttribute('data-id')) : 0;
    let max = 999;
    if (bookId) {
        max = await getBookStock(bookId);
    } else if (input.getAttribute('max')) {
        max = parseInt(input.getAttribute('max')) || 999;
    }
    if (val > max) {
        const title = infoCol ? (infoCol.getAttribute('data-title') || 'Sách') : 'Sách';
        showStockLimitPopup(title, max);
        input.value = max;
    }
}

async function normalizeDetailQtyInput(input) {
    if (!input) return;
    let val = parseInt(input.value);
    const infoCol = document.querySelector('.detail-info-column');
    const bookId = infoCol ? parseInt(infoCol.getAttribute('data-id')) : 0;
    let max = 999;
    if (bookId) {
        max = await getBookStock(bookId);
    } else if (input.getAttribute('max')) {
        max = parseInt(input.getAttribute('max')) || 999;
    }
    if (isNaN(val) || val < 1) {
        input.value = 1;
    } else if (val > max) {
        const title = infoCol ? (infoCol.getAttribute('data-title') || 'Sách') : 'Sách';
        showStockLimitPopup(title, max);
        input.value = max;
    } else {
        input.value = val;
    }
}

// Thêm vào giỏ từ trang chi tiết
function onDetailAddToCart() {
    const infoCol = document.querySelector('.detail-info-column');
    if (!infoCol) return;
    const bookId = parseInt(infoCol.getAttribute('data-id'));
    const qty = parseInt(document.getElementById('detailQuantityInput') ? document.getElementById('detailQuantityInput').value : 1) || 1;
    if (bookId) {
        addToCart(bookId, qty);
    }
}

// Mua ngay từ trang chi tiết (Không gộp vào giỏ hàng, chỉ mua duy nhất sách được chọn)
function onDetailBuyNow() {
    if (!isUserLoggedIn()) {
        promptLoginRequired('mua sách ngay');
        return;
    }
    const infoCol = document.querySelector('.detail-info-column');
    if (!infoCol) return;
    const bookId = parseInt(infoCol.getAttribute('data-id'));
    const qty = parseInt(document.getElementById('detailQuantityInput') ? document.getElementById('detailQuantityInput').value : 1) || 1;
    if (!bookId) return;

    const title = infoCol.getAttribute('data-title') || (document.querySelector('.product-detail-title') ? document.querySelector('.product-detail-title').textContent.trim() : 'Sách');
    const price = parseFloat(infoCol.getAttribute('data-price')) || 0;
    const formattedPrice = formatVNCurrency(price);
    const image = infoCol.getAttribute('data-image') || (document.getElementById('detailBookImage') ? document.getElementById('detailBookImage').src : '');
    const author = infoCol.getAttribute('data-author') || 'Nhiều tác giả';
    const publisher = infoCol.getAttribute('data-publisher') || 'NXB Tri Thức';
    const category = infoCol.getAttribute('data-category') || 'Tổng hợp';
    const isbnEl = document.querySelector('.product-isbn');
    const code = isbnEl ? isbnEl.textContent.replace('ISBN:', '').trim() : ('MS' + String(bookId).padStart(3, '0'));

    const stockVal = parseInt(infoCol.getAttribute('data-stock'));
    if (!isNaN(stockVal) && stockVal <= 0) {
        notifyOutOfStock(title);
        return;
    }
    if (!isNaN(stockVal) && qty > stockVal) {
        if (typeof showStockLimitPopup === 'function') {
            showStockLimitPopup(title, stockVal);
        } else {
            showToast(`Số lượng sách trong kho chỉ còn ${stockVal} cuốn!`);
        }
        return;
    }

    const buyNowItem = {
        id: bookId,
        code: code,
        title: title,
        author: author,
        publisher: publisher,
        category: category,
        price: price,
        formattedPrice: formattedPrice,
        image: image,
        quantity: qty
    };
    sessionStorage.setItem('bookstore_buy_now', JSON.stringify(buyNowItem));
    window.location.href = `/checkout?buyNow=true&bookId=${bookId}&quantity=${qty}`;
}

function toggleCartDrawer() {
    toggleCartPopover();
}

function renderCartDrawerItems() {
    // Được duy trì cho tính tương thích
}

function updateItemQuantity(bookId, delta) {
    changeCartItemQty(bookId, delta);
}

function formatMoney(amount) {
    return new Intl.NumberFormat('vi-VN').format(amount) + ' đ';
}

function escapeHtml(str) {
    if (!str) return '';
    return String(str)
        .replace(/&/g, '&amp;')
        .replace(/</g, '&lt;')
        .replace(/>/g, '&gt;')
        .replace(/"/g, '&quot;')
        .replace(/'/g, '&#039;');
}

function removeDiacritics(str) {
    if (!str) return '';
    return String(str).normalize('NFD')
        .replace(/[\u0300-\u036f]/g, '')
        .replace(/đ/g, 'd')
        .replace(/Đ/g, 'd')
        .toLowerCase();
}

/* ==========================================================================
   8. TOAST NOTIFICATION
   ========================================================================== */
function showToast(message) {
    let container = document.getElementById('toastContainer');
    if (!container) {
        container = document.createElement('div');
        container.id = 'toastContainer';
        container.className = 'toast-container';
        document.body.appendChild(container);
    }

    const toast = document.createElement('div');
    toast.className = 'toast';
    toast.innerHTML = `<i class="fas fa-info-circle"></i> <span>${message}</span>`;
    container.appendChild(toast);

    setTimeout(() => {
        toast.style.opacity = '0';
        toast.style.transform = 'translateX(50px)';
        toast.style.transition = 'all 0.3s ease';
        setTimeout(() => toast.remove(), 300);
    }, 3500);
}

/* ==========================================================================
   9. HEADER NAVIGATION BAR & INFO MODALS HANDLERS (TRANG CHỦ, GIỚI THIỆU, DANH MỤC, BÁN CHẠY, KM, LIÊN HỆ)
   ========================================================================== */

function toggleNavCategoryDropdown(e) {
    if (e) e.stopPropagation();
    const dropdown = document.getElementById('navCategoryDropdown');
    if (!dropdown) return;
    const isShown = dropdown.classList.contains('show');
    if (isShown) {
        dropdown.classList.remove('show');
    } else {
        dropdown.classList.add('show');
    }
}

document.addEventListener('click', (e) => {
    const dropdown = document.getElementById('navCategoryDropdown');
    const wrapper = document.getElementById('navCategoryDropdownWrapper');
    if (dropdown && wrapper && !wrapper.contains(e.target)) {
        dropdown.classList.remove('show');
    }
});

function selectNavCategory(e, category) {
    if (e) {
        e.stopPropagation();
    }
    const dropdown = document.getElementById('navCategoryDropdown');
    if (dropdown) dropdown.classList.remove('show');

    // Điều hướng trực tiếp sang trang Danh mục riêng biệt (theo Ảnh mẫu 2)
    window.location.href = 'category?name=' + encodeURIComponent(category);
}

/**
 * Xử lý sắp xếp trên trang Category
 */
function onCategorySortChange(sortVal) {
    const grid = document.getElementById('categoryBookGrid');
    if (!grid) {
        const url = new URL(window.location.href);
        url.searchParams.set('sort', sortVal);
        window.location.href = url.toString();
        return;
    }

    const cards = Array.from(grid.querySelectorAll('.category-book-card'));
    if (!cards.length) return;

    cards.sort((a, b) => {
        const idA = parseInt(a.getAttribute('data-id') || '0', 10);
        const idB = parseInt(b.getAttribute('data-id') || '0', 10);
        const priceA = parseFloat(a.getAttribute('data-price') || '0');
        const priceB = parseFloat(b.getAttribute('data-price') || '0');
        const ratingA = parseFloat(a.getAttribute('data-rating') || '0');
        const ratingB = parseFloat(b.getAttribute('data-rating') || '0');
        const isBestsellerA = a.getAttribute('data-bestseller') === 'true';
        const isBestsellerB = b.getAttribute('data-bestseller') === 'true';

        if (sortVal === 'bestseller') {
            if (isBestsellerA && !isBestsellerB) return -1;
            if (!isBestsellerA && isBestsellerB) return 1;
            return idB - idA;
        } else if (sortVal === 'price_asc') {
            return priceA - priceB;
        } else if (sortVal === 'price_desc') {
            return priceB - priceA;
        } else if (sortVal === 'rating') {
            return ratingB - ratingA;
        } else {
            // newest
            return idB - idA;
        }
    });

    cards.forEach(card => grid.appendChild(card));
}

/**
 * Khởi tạo trang Category chuyên biệt (hỗ trợ cả server-side và static client-side)
 */
function initCategoryPage() {
    const pageTitleEl = document.getElementById('categoryPageTitle');
    const pageCountEl = document.getElementById('categoryPageCount');
    const bookGrid = document.getElementById('categoryBookGrid');
    const breadcrumb = document.getElementById('categoryBreadcrumb');
    if (!pageTitleEl || !bookGrid) return;

    const urlParams = new URLSearchParams(window.location.search);
    const catName = urlParams.get('name') || urlParams.get('category') || 'Tất cả';

    if (pageTitleEl.textContent.includes('${CATEGORY_TITLE}') || pageTitleEl.textContent.trim() === '') {
        pageTitleEl.textContent = catName;
    }
    if (breadcrumb && (breadcrumb.textContent.includes('${CATEGORY_TITLE}') || breadcrumb.textContent.trim() === '')) {
        breadcrumb.textContent = catName;
    }
    document.title = (pageTitleEl.textContent || catName) + ' - Bookora | Tiệm Sách Tri Thức';

    // Nếu các thẻ sách chưa được render (vd mở trực tiếp file static category.html)
    if (!bookGrid.querySelector('.category-book-card') || bookGrid.innerHTML.includes('${CATEGORY_BOOK_GRID}')) {
        fetch(`/api/books?category=${encodeURIComponent(catName)}`)
            .then(res => res.json())
            .then(books => {
                if (pageCountEl) {
                    pageCountEl.innerHTML = `(Tìm thấy <strong style="color: #e05828;">${books.length}</strong> cuốn sách)`;
                }
                if (!books.length) {
                    bookGrid.innerHTML = `
                        <div style="grid-column: 1 / -1; text-align: center; padding: 60px 20px;">
                            <i class="fas fa-book-open" style="font-size: 48px; color: #cbd5e1; margin-bottom: 16px;"></i>
                            <h3 style="color: #475569; font-size: 18px; margin-bottom: 8px;">Chưa có sách thuộc danh mục này</h3>
                            <p style="color: #94a3b8; font-size: 14px;">Vui lòng chọn danh mục khác hoặc quay lại trang chủ.</p>
                            <a href="home" style="display: inline-block; margin-top: 16px; padding: 10px 20px; background: #e05828; color: white; border-radius: 6px; text-decoration: none; font-weight: 600;">Quay lại Trang Chủ</a>
                        </div>
                    `;
                    return;
                }
                let html = '';
                books.forEach(b => {
                    const outBadge = b.isOutOfStock ? '<div class="category-book-out-badge">Hết hàng</div>' : '';
                    const origPrice = (b.originalPrice && b.originalPrice > b.price) 
                        ? `<span class="category-book-original-price">${formatVNCurrency(b.originalPrice)}</span>` 
                        : '';
                    html += `
                        <div class="category-book-card" data-id="${b.id}" data-title="${b.title}" data-price="${b.price}" data-rating="${b.rating}" data-bestseller="${b.isBestSeller}" data-stock="${b.stock}" onclick="window.location.href='book?id=${b.id}'">
                            <div class="category-book-cover-wrap">
                                <img src="${b.image}" alt="${b.title}" class="category-book-cover" loading="lazy" onerror="this.src='https://images.unsplash.com/photo-1544947950-fa07a98d237f?w=500';">
                                ${outBadge}
                            </div>
                            <div class="category-book-info">
                                <h3 class="category-book-title" title="${b.title}">${b.title}</h3>
                                <p class="category-book-author">${b.author}</p>
                                <div class="category-book-price-row">
                                    <span class="category-book-price">${b.formattedPrice || formatVNCurrency(b.price)}</span>
                                    ${origPrice}
                                </div>
                            </div>
                        </div>
                    `;
                });
                bookGrid.innerHTML = html;
            })
            .catch(() => {});
    }
}

/**
 * Kiểm tra URL param khi trang chủ tải
 */
function checkUrlCategoryParam() {
    const urlParams = new URLSearchParams(window.location.search);
    if (urlParams.has('category')) {
        const cat = urlParams.get('category');
        if (cat) {
            setTimeout(() => {
                selectNavCategory(null, cat);
            }, 100);
        }
    }
}

function handleNavBestSellers() {
    const sortSelect = document.getElementById('sortFilter') || document.getElementById('filterSort');
    const catalogEl = document.getElementById('catalog') || document.querySelector('.catalog-section');
    
    if (sortSelect) {
        // Đang ở trang chủ
        sortSelect.value = 'rating_desc';
        onFilterChange();
        if (catalogEl) catalogEl.scrollIntoView({ behavior: 'smooth' });
        showToast('🔥 Đang hiển thị danh sách <strong>Sách Bán Chạy Nhất</strong> tại Bookora!');
    } else {
        // Đang ở trang khác
        window.location.href = 'home?sort=bestseller#catalog';
    }
}

/* Modals Giới Thiệu */
function openAboutModal() {
    const modal = document.getElementById('aboutModal');
    const backdrop = document.getElementById('navInfoModalBackdrop');
    if (modal && backdrop) {
        backdrop.classList.add('active');
        modal.classList.add('active');
    }
}

function closeAboutModal() {
    const modal = document.getElementById('aboutModal');
    const backdrop = document.getElementById('navInfoModalBackdrop');
    if (modal && backdrop) {
        modal.classList.remove('active');
        backdrop.classList.remove('active');
    }
}

/* Modals Khuyến Mãi */
function openPromotionModal() {
    const modal = document.getElementById('promotionModal');
    const backdrop = document.getElementById('navInfoModalBackdrop');
    if (modal && backdrop) {
        backdrop.classList.add('active');
        modal.classList.add('active');
    }
}

function closePromotionModal() {
    const modal = document.getElementById('promotionModal');
    const backdrop = document.getElementById('navInfoModalBackdrop');
    if (modal && backdrop) {
        modal.classList.remove('active');
        backdrop.classList.remove('active');
    }
}

function copyPromoCode(code) {
    if (!code) return;
    navigator.clipboard.writeText(code).then(() => {
        showToast(`🎉 Đã sao chép mã ưu đãi <strong>${code}</strong> vào bộ nhớ tạm!`);
    }).catch(() => {
        showToast(`Mã ưu đãi của bạn: <strong>${code}</strong>`);
    });
}

/* Modals Liên Hệ */
function openContactModal() {
    const modal = document.getElementById('contactModal');
    const backdrop = document.getElementById('navInfoModalBackdrop');
    if (modal && backdrop) {
        backdrop.classList.add('active');
        modal.classList.add('active');
    }
}

function closeContactModal() {
    const modal = document.getElementById('contactModal');
    const backdrop = document.getElementById('navInfoModalBackdrop');
    if (modal && backdrop) {
        modal.classList.remove('active');
        backdrop.classList.remove('active');
    }
}

function handleSendContact(e) {
    if (e) e.preventDefault();
    const nameInput = document.getElementById('contactName');
    const emailInput = document.getElementById('contactEmail');
    const messageInput = document.getElementById('contactMessage');

    const name = nameInput ? nameInput.value.trim() : '';
    if (!name) {
        showToast('⚠️ Vui lòng nhập họ và tên của bạn!');
        return false;
    }

    if (nameInput) nameInput.value = '';
    if (emailInput) emailInput.value = '';
    if (messageInput) messageInput.value = '';

    closeContactModal();
    showToast(`💌 Cảm ơn bạn <strong>${name}</strong>! Bookora đã nhận được tin nhắn và sẽ phản hồi qua email/SĐT sớm nhất.`);
    return false;
}

function closeAllInfoModals() {
    closeAboutModal();
    closePromotionModal();
    closeContactModal();
}

/* ==========================================================================
   CATEGORY CATALOG PAGE INTERACTION LOGIC
   ========================================================================== */
function filterCategoryStatus(btn, status) {
    if (!btn) return;
    
    // Cập nhật trạng thái active cho nút lọc
    const container = btn.closest('.status-pills-list');
    if (container) {
        container.querySelectorAll('.status-pill').forEach(b => b.classList.remove('active'));
    }
    btn.classList.add('active');

    const cards = document.querySelectorAll('#bookGrid .book-card');
    let visibleCount = 0;

    cards.forEach(card => {
        const isOutOfStock = card.classList.contains('is-out-of-stock') || card.getAttribute('data-is-out-of-stock') === 'true';
        const hasBestseller = card.querySelector('.badge-bestseller') !== null;
        const hasDiscount = card.querySelector('.badge-discount') !== null;
        
        let match = false;
        if (status === 'all') {
            match = true;
        } else if (status === 'instock') {
            match = !isOutOfStock;
        } else if (status === 'bestseller') {
            match = hasBestseller;
        } else if (status === 'discount') {
            match = hasDiscount;
        }

        if (match) {
            card.style.display = '';
            visibleCount++;
        } else {
            card.style.display = 'none';
        }
    });

    // Cập nhật số lượng sách hiển thị
    const countEl = document.getElementById('categoryPageCount');
    if (countEl) {
        countEl.textContent = visibleCount;
    }
}

function onCategorySortChange(sortVal) {
    const urlParams = new URLSearchParams(window.location.search);
    const catName = urlParams.get('name') || urlParams.get('category') || 'Tất cả';
    urlParams.set('name', catName);
    urlParams.set('sort', sortVal);
    window.location.href = `category?${urlParams.toString()}`;
}

// Global window bindings to guarantee inline event attributes execute seamlessly
window.formatVNCurrency = formatVNCurrency;
window.formatMoney = formatMoney;
window.goToBookDetail = goToBookDetail;
window.quickViewBook = quickViewBook;
window.openQuickView = openQuickView;
window.closeQuickView = closeQuickView;
window.changeModalQty = changeModalQty;
window.addModalBookToCart = addModalBookToCart;
window.addModalItemToCart = addModalItemToCart;
window.buyNowFromModal = buyNowFromModal;
window.notifyOutOfStock = notifyOutOfStock;
window.notifyOutOfStockFromModal = notifyOutOfStockFromModal;
window.toggleChatbot = toggleChatbot;
window.closeChatbot = closeChatbot;
window.openChatbot = openChatbot;
window.showChatbotGreeting = showChatbotGreeting;
window.hideChatbotGreeting = hideChatbotGreeting;
window.dismissChatbotGreeting = dismissChatbotGreeting;
window.sendChatbotPrompt = sendChatbotPrompt;
window.sendChatbotMessage = sendChatbotMessage;
window.toggleCartPopover = toggleCartPopover;
window.showCartPopover = showCartPopover;
window.showCartPopoverAuto = showCartPopoverAuto;
window.hideCartPopover = hideCartPopover;
window.validateDetailQtyInput = validateDetailQtyInput;
window.normalizeDetailQtyInput = normalizeDetailQtyInput;
window.validateModalQtyInput = validateModalQtyInput;
window.normalizeModalQtyInput = normalizeModalQtyInput;
window.validateCartItemQtyInput = validateCartItemQtyInput;
window.onCartInputQtyChange = onCartInputQtyChange;
window.onCartInputQtyBlur = onCartInputQtyBlur;
window.addToCart = addToCart;
window.saveCart = saveCart;
window.updateCartUI = updateCartUI;
window.renderCartPopoverItems = renderCartPopoverItems;
window.removeFromCart = removeFromCart;
window.confirmRemoveFromCart = confirmRemoveFromCart;
window.confirmExecuteCartRemove = confirmExecuteCartRemove;
window.closeCartRemoveModal = closeCartRemoveModal;
window.proceedToCheckout = proceedToCheckout;
window.checkoutCart = checkoutCart;
window.initCartPage = initCartPage;
window.renderCartPageUI = renderCartPageUI;
window.changeCartItemQty = changeCartItemQty;
window.updateItemQuantity = updateItemQuantity;
window.adjustDetailQty = adjustDetailQty;
window.onDetailAddToCart = onDetailAddToCart;
window.onDetailBuyNow = onDetailBuyNow;
window.showToast = showToast;
window.toggleNavCategoryDropdown = toggleNavCategoryDropdown;
window.handleNavBestSellers = handleNavBestSellers;
window.openAboutModal = openAboutModal;
window.closeAboutModal = closeAboutModal;
window.openPromotionModal = openPromotionModal;
window.closePromotionModal = closePromotionModal;
window.openContactModal = openContactModal;
window.closeContactModal = closeContactModal;
window.handleSendContact = handleSendContact;
window.closeAllInfoModals = closeAllInfoModals;
window.filterCategoryStatus = filterCategoryStatus;
window.onCategorySortChange = onCategorySortChange;
window.onFilterChange = onFilterChange;
window.onSortChange = onSortChange;
window.resetAllFilters = resetAllFilters;
window.copyPromoCode = copyPromoCode;
window.applyPromoSearch = function(code) {
    const inp = document.getElementById('searchInput');
    if (inp) { inp.value = code; }
    onFilterChange();
};
window.showStockLimitPopup = showStockLimitPopup;
window.closeStockLimitModal = closeStockLimitModal;
window.clampCartQuantitiesToStock = clampCartQuantitiesToStock;
window.getBookStock = getBookStock;
window.hideSuggestions = hideSuggestions;

/* ==========================================================================
   HỆ THỐNG ĐÁNH GIÁ SÁCH (BOOK REVIEWS & RATINGS)
   ========================================================================== */
let currentReviewBookId = null;
let currentReviewEligibility = null;
let selectedReviewImages = [];
let reviewImageUploadingCount = 0;

function initBookReviews() {
    const bookIdInput = document.getElementById('reviewBookId');
    if (!bookIdInput) return;
    const bookId = parseInt(bookIdInput.value) || 0;
    if (bookId <= 0) return;

    currentReviewBookId = bookId;
    loadBookReviews(bookId);
    checkReviewEligibility(bookId);
}

function loadBookReviews(bookId) {
    const listEl = document.getElementById('bookReviewsList');
    if (!listEl) return;

    fetch(`/api/reviews?bookId=${bookId}`)
        .then(res => res.json())
        .then(data => {
            const reviews = (data && Array.isArray(data.reviews)) ? data.reviews : [];
            const reviewCount = (data && typeof data.reviewCount === 'number') ? data.reviewCount : reviews.length;

            if (!data || !data.success || reviewCount === 0 || reviews.length === 0) {
                const avgEl = document.getElementById('detailAvgScore');
                if (avgEl) {
                    avgEl.textContent = '—';
                    avgEl.style.fontSize = '32px';
                    avgEl.style.color = '#94a3b8';
                }
                const starDisplay = document.getElementById('detailStarDisplay');
                if (starDisplay) {
                    starDisplay.innerHTML = '<span style="color: #94a3b8; font-size: 13.5px; font-weight: 500; font-style: italic;"><i class="far fa-star" style="color: #cbd5e1;"></i> Hiện chưa có đánh giá nào</span>';
                }
                const totalEl = document.getElementById('detailTotalReviews');
                if (totalEl) totalEl.textContent = '(0 đánh giá)';
                for (let i = 1; i <= 5; i++) {
                    const bar = document.getElementById(`barStar${i}`);
                    const cntEl = document.getElementById(`cntStar${i}`);
                    if (bar) bar.style.width = '0%';
                    if (cntEl) cntEl.textContent = '0';
                }
                listEl.innerHTML = `<div class="no-reviews-msg" style="text-align:center; padding:28px; color:#64748b; font-size:14px; background:#f8fafc; border-radius:8px;">
                    <i class="far fa-comment-dots" style="font-size:24px; margin-bottom:8px; display:block; color:#cbd5e1;"></i>
                    Hiện chưa có đánh giá nào cho cuốn sách này. Hãy là người đầu tiên mua và viết cảm nhận!
                </div>`;
                return;
            }

            // 1. Cập nhật điểm trung bình và tổng số lượng đánh giá
            const rawAvg = (data && data.averageRating !== undefined) ? data.averageRating : 5.0;
            const avgRating = parseFloat(rawAvg) || 5.0;

            const avgEl = document.getElementById('detailAvgScore');
            if (avgEl) {
                avgEl.textContent = avgRating.toFixed(1);
                avgEl.style.fontSize = '42px';
                avgEl.style.color = '#b91c1c';
            }

            const totalEl = document.getElementById('detailTotalReviews');
            if (totalEl) {
                totalEl.textContent = `(${reviewCount} đánh giá hợp lệ)`;
            }

            // 2. Cập nhật hiển thị số sao trung bình
            const starDisplay = document.getElementById('detailStarDisplay');
            if (starDisplay) {
                let starsHtml = '';
                for (let s = 1; s <= 5; s++) {
                    if (s <= Math.floor(avgRating)) {
                        starsHtml += '<i class="fas fa-star" style="color:#f59e0b; margin-right:2px;"></i>';
                    } else if (s - 0.5 <= avgRating) {
                        starsHtml += '<i class="fas fa-star-half-alt" style="color:#f59e0b; margin-right:2px;"></i>';
                    } else {
                        starsHtml += '<i class="far fa-star" style="color:#cbd5e1; margin-right:2px;"></i>';
                    }
                }
                starDisplay.innerHTML = starsHtml;
            }

            // 3. Cập nhật thanh đếm sao chi tiết (Breakdown 1-5 sao)
            const ratingCounts = data.ratingCounts || {};
            for (let i = 1; i <= 5; i++) {
                const count = ratingCounts[i] !== undefined ? ratingCounts[i] : (ratingCounts[String(i)] || 0);
                const percent = reviewCount > 0 ? Math.round((count / reviewCount) * 100) : 0;
                const bar = document.getElementById(`barStar${i}`);
                const cntEl = document.getElementById(`cntStar${i}`);
                if (bar) bar.style.width = `${percent}%`;
                if (cntEl) cntEl.textContent = `${count}`;
            }

            // 4. Render danh sách từng đánh giá của khách hàng
            let html = '';
            reviews.forEach(r => {
                let starsHtml = '';
                const rRating = parseInt(r.rating) || 5;
                for (let s = 1; s <= 5; s++) {
                    if (s <= rRating) {
                        starsHtml += '<i class="fas fa-star" style="color:#f59e0b; margin-right:1px;"></i>';
                    } else {
                        starsHtml += '<i class="far fa-star" style="color:#cbd5e1; margin-right:1px;"></i>';
                    }
                }

                const avatarSrc = r.avatar || 'https://images.unsplash.com/photo-1535713875002-d1d0cf377fde?w=150';
                const displayName = r.fullName || r.username || 'Khách hàng';
                const imgs = Array.isArray(r.images) ? r.images.filter(Boolean) : [];
                let imagesHtml = '';
                if (imgs.length > 0) {
                    imagesHtml = `<div class="review-images-gallery" style="display: flex; gap: 8px; flex-wrap: wrap; margin-top: 10px;">`
                        + imgs.map(imgUrl => `<img src="${escapeHtml(imgUrl)}" alt="Ảnh đánh giá sản phẩm" onclick="openReviewImageLightbox('${escapeHtml(imgUrl)}')" style="width: 78px; height: 78px; object-fit: cover; border-radius: 8px; border: 1px solid #e2e8f0; cursor: zoom-in; transition: transform 0.15s;" onmouseover="this.style.transform='scale(1.04)'" onmouseout="this.style.transform='scale(1)'" onerror="this.style.display='none'">`).join('')
                        + `</div>`;
                }

                html += `
                    <div class="review-item-card" style="padding: 16px 0; border-bottom: 1px solid #f1f5f9; display: flex; gap: 14px; align-items: flex-start;">
                        <img src="${avatarSrc}" alt="${escapeHtml(displayName)}" style="width: 42px; height: 42px; border-radius: 50%; object-fit: cover; border: 1px solid #e2e8f0; flex-shrink: 0;" onerror="this.src='https://images.unsplash.com/photo-1535713875002-d1d0cf377fde?w=150';">
                        <div class="review-item-body" style="flex: 1;">
                            <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 4px;">
                                <strong style="font-size: 14px; color: #1e293b; font-weight: 600;">${escapeHtml(displayName)}</strong>
                                <span style="font-size: 12px; color: #94a3b8;"><i class="far fa-clock"></i> ${escapeHtml(r.createdAt || 'Vừa xong')}</span>
                            </div>
                            <div class="review-stars-row" style="font-size: 13px; margin-bottom: 8px;">
                                ${starsHtml}
                                <span style="font-size: 12px; color: #16a34a; margin-left: 8px; font-weight: 500;"><i class="fas fa-circle-check"></i> Đã mua hàng tại Bookora</span>
                            </div>
                            <div class="review-content-text" style="font-size: 14px; color: #334155; line-height: 1.5; white-space: pre-line;">${escapeHtml(r.content || '')}</div>
                            ${imagesHtml}
                        </div>
                    </div>`;
            });

            listEl.innerHTML = html;
        })
        .catch(err => {
            console.error("Lỗi tải đánh giá:", err);
            listEl.innerHTML = `<div style="text-align:center; padding:16px; color:#ef4444;">Không thể tải danh sách đánh giá. Vui lòng thử lại sau!</div>`;
        });
}

function checkReviewEligibility(bookId) {
    const textEl = document.getElementById('eligibilityStatusText');
    const openBtn = document.getElementById('btnOpenReviewModal');

    fetch(`/api/reviews/eligible?bookId=${bookId}`)
        .then(res => res.json())
        .then(data => {
            currentReviewEligibility = data;
            if (!data.loggedIn) {
                if (textEl) textEl.innerHTML = `<span style="color:#d97706;"><i class="fas fa-lock"></i> Vui lòng <a href="login" style="color:#0284c7; font-weight:600; text-decoration:underline;">đăng nhập</a> để gửi đánh giá sản phẩm.</span>`;
            } else if (data.hasReviewed) {
                if (textEl) textEl.innerHTML = `<span style="color:#059669; font-weight:600;"><i class="fas fa-circle-check"></i> Bạn đã đánh giá sản phẩm này rồi (mỗi khách hàng chỉ được đánh giá 1 lần).</span>`;
                if (openBtn) {
                    openBtn.innerHTML = '<i class="fas fa-check-circle"></i> Đã đánh giá';
                    openBtn.style.background = '#e2e8f0';
                    openBtn.style.color = '#475569';
                    openBtn.style.cursor = 'not-allowed';
                    openBtn.title = 'Bạn đã đánh giá sản phẩm này rồi';
                }
            } else if (data.eligible) {
                if (textEl) textEl.innerHTML = `<span style="color:#16a34a; font-weight:600;"><i class="fas fa-circle-check"></i> Bạn đã mua sách này và đơn hàng đã giao thành công. Đủ điều kiện gửi đánh giá!</span>`;
                if (openBtn) {
                    openBtn.innerHTML = '<i class="fas fa-pen"></i> Viết đánh giá';
                    openBtn.style.background = '#0284c7';
                    openBtn.style.color = 'white';
                    openBtn.style.cursor = 'pointer';
                    openBtn.title = 'Viết đánh giá sản phẩm';
                }
            } else {
                if (textEl) textEl.innerHTML = `<span style="color:#dc2626;"><i class="fas fa-circle-xmark"></i> ${escapeHtml(data.message)}</span>`;
            }
        })
        .catch(err => {
            console.error("Lỗi kiểm tra điều kiện đánh giá:", err);
        });
}

function openReviewModal(bookId, orderId) {
    const targetBookId = bookId || currentReviewBookId;
    if (!targetBookId) {
        showToast("⚠️ Vui lòng chọn sách để đánh giá!");
        return;
    }

    if (currentReviewEligibility && !currentReviewEligibility.loggedIn) {
        showToast("⚠️ Vui lòng đăng nhập để đánh giá sách!");
        window.location.href = 'login?require_login=true';
        return;
    }

    if (currentReviewEligibility && currentReviewEligibility.hasReviewed) {
        showToast("ℹ️ Bạn đã đánh giá sản phẩm này rồi! Mỗi khách hàng chỉ được đánh giá 1 lần.");
        return;
    }

    if (currentReviewEligibility && !currentReviewEligibility.eligible) {
        const msg = currentReviewEligibility.message || "Bạn chỉ có thể đánh giá sách đã mua!";
        showToast(`⚠️ ${msg}`);
        return;
    }

    selectedReviewImages = [];
    reviewImageUploadingCount = 0;
    const imgInput = document.getElementById('reviewImageInput');
    if (imgInput) imgInput.value = '';
    const contentInput = document.getElementById('reviewContentInput');
    if (contentInput) contentInput.value = '';
    selectReviewStar(5);
    renderReviewImagePreviews();

    const modal = document.getElementById('reviewModal');
    const alertBox = document.getElementById('reviewAlertBox');
    if (alertBox) alertBox.style.display = 'none';

    if (orderId) {
        const ordInput = document.getElementById('reviewOrderId');
        if (ordInput) ordInput.value = orderId;
    }

    if (modal) {
        modal.style.display = 'flex';
    }
}

function handleReviewImagesSelected(input) {
    if (!input || !input.files || input.files.length === 0) return;
    const files = Array.from(input.files);
    const remainingSlots = 4 - selectedReviewImages.length;

    if (remainingSlots <= 0) {
        showToast("⚠️ Bạn chỉ được đính kèm tối đa 4 hình ảnh cho mỗi đánh giá.");
        input.value = '';
        return;
    }

    const toProcess = files.slice(0, remainingSlots);
    if (files.length > remainingSlots) {
        showToast(`ℹ️ Đã chọn ${remainingSlots} ảnh đầu tiên (tối đa 4 ảnh).`);
    }

    toProcess.forEach(file => {
        if (!file.type.startsWith('image/')) {
            showToast(`⚠️ File "${file.name}" không phải hình ảnh hợp lệ.`);
            return;
        }
        if (file.size > 5 * 1024 * 1024) {
            showToast(`⚠️ Ảnh "${file.name}" vượt quá giới hạn 5MB.`);
            return;
        }

        const reader = new FileReader();
        reader.onload = function(ev) {
            const base64Data = ev.target.result;
            reviewImageUploadingCount++;
            renderReviewImagePreviews();

            fetch('/api/reviews/upload-image', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json; charset=UTF-8' },
                body: JSON.stringify({ imageData: base64Data })
            })
            .then(res => res.json())
            .then(data => {
                reviewImageUploadingCount = Math.max(0, reviewImageUploadingCount - 1);
                if (data && data.success && data.imageUrl) {
                    if (selectedReviewImages.length < 4) {
                        selectedReviewImages.push(data.imageUrl);
                    }
                } else {
                    showToast(`⚠️ ${data?.message || 'Không thể tải ảnh lên!'}`);
                }
                renderReviewImagePreviews();
            })
            .catch(() => {
                reviewImageUploadingCount = Math.max(0, reviewImageUploadingCount - 1);
                showToast("⚠️ Lỗi kết nối khi tải ảnh đánh giá.");
                renderReviewImagePreviews();
            });
        };
        reader.readAsDataURL(file);
    });

    input.value = '';
}

function removeReviewImage(index) {
    if (index >= 0 && index < selectedReviewImages.length) {
        selectedReviewImages.splice(index, 1);
        renderReviewImagePreviews();
    }
}

function renderReviewImagePreviews() {
    const container = document.getElementById('reviewImagePreviewList');
    if (!container) return;

    let html = selectedReviewImages.map((url, idx) => `
        <div style="position: relative; width: 68px; height: 68px; border-radius: 8px; overflow: hidden; border: 1px solid #cbd5e1;">
            <img src="${escapeHtml(url)}" alt="Ảnh đính kèm" style="width: 100%; height: 100%; object-fit: cover;">
            <button type="button" onclick="removeReviewImage(${idx})" title="Xóa ảnh này" style="position: absolute; top: 2px; right: 2px; width: 20px; height: 20px; border-radius: 50%; border: none; background: rgba(15, 23, 42, 0.75); color: white; font-size: 11px; cursor: pointer; display: flex; align-items: center; justify-content: center;">
                <i class="fas fa-times"></i>
            </button>
        </div>
    `).join('');

    for (let i = 0; i < reviewImageUploadingCount; i++) {
        html += `
            <div style="width: 68px; height: 68px; border-radius: 8px; border: 1px dashed #0284c7; background: #f0f9ff; display: flex; align-items: center; justify-content: center; color: #0284c7;">
                <i class="fas fa-spinner fa-spin"></i>
            </div>
        `;
    }

    container.innerHTML = html;
}

function openReviewImageLightbox(src) {
    if (!src) return;
    let overlay = document.getElementById('reviewImageLightboxOverlay');
    if (!overlay) {
        overlay = document.createElement('div');
        overlay.id = 'reviewImageLightboxOverlay';
        overlay.style.cssText = 'display:none; position:fixed; inset:0; background:rgba(15,23,42,0.85); z-index:999999; justify-content:center; align-items:center; padding:24px; cursor:zoom-out;';
        overlay.innerHTML = `
            <button type="button" aria-label="Đóng ảnh" style="position:fixed; top:20px; right:24px; width:40px; height:40px; border-radius:50%; border:none; background:rgba(255,255,255,0.2); color:white; font-size:18px; cursor:pointer;">
                <i class="fas fa-times"></i>
            </button>
            <img id="reviewLightboxImg" src="" alt="Xem ảnh đánh giá" style="max-width:92vw; max-height:88vh; border-radius:12px; box-shadow:0 20px 50px rgba(0,0,0,0.5); object-fit:contain;" onclick="event.stopPropagation()">
        `;
        overlay.onclick = function() { overlay.style.display = 'none'; };
        document.body.appendChild(overlay);
    }
    const imgEl = document.getElementById('reviewLightboxImg');
    if (imgEl) imgEl.src = src;
    overlay.style.display = 'flex';
}

function closeReviewModal() {
    const modal = document.getElementById('reviewModal');
    if (modal) modal.style.display = 'none';
}

function selectReviewStar(star) {
    const starInput = document.getElementById('selectedStarRating');
    if (starInput) starInput.value = star;

    const stars = document.querySelectorAll('.interactive-star-rating .review-star');
    stars.forEach((s, idx) => {
        if (idx < star) {
            s.style.color = '#f59e0b';
        } else {
            s.style.color = '#cbd5e1';
        }
    });

    const labels = ["", "Rất không hài lòng (1 sao)", "Không hài lòng (2 sao)", "Bình thường (3 sao)", "Hài lòng (4 sao)", "Rất tuyệt vời (5 sao)"];
    const labelEl = document.getElementById('starTextLabel');
    if (labelEl) labelEl.textContent = labels[star] || `${star} sao`;
}

function hoverReviewStar(star) {
    const stars = document.querySelectorAll('.interactive-star-rating .review-star');
    stars.forEach((s, idx) => {
        if (idx < star) {
            s.style.color = '#fcd34d';
        } else {
            s.style.color = '#cbd5e1';
        }
    });
}

function resetReviewStars() {
    const currentStar = parseInt(document.getElementById('selectedStarRating')?.value || '5');
    selectReviewStar(currentStar);
}

function submitBookReview(e) {
    if (e) e.preventDefault();

    const bookId = parseInt(document.getElementById('reviewBookId')?.value || currentReviewBookId || '0');
    const rating = parseInt(document.getElementById('selectedStarRating')?.value || '5');
    const content = document.getElementById('reviewContentInput')?.value?.trim() || '';
    const orderId = document.getElementById('reviewOrderId')?.value || '';
    const alertBox = document.getElementById('reviewAlertBox');
    const btnSubmit = document.getElementById('btnSubmitReview');

    if (bookId <= 0) {
        if (alertBox) {
            alertBox.style.display = 'block';
            alertBox.style.background = '#fef2f2';
            alertBox.style.color = '#991b1b';
            alertBox.style.border = '1px solid #fecaca';
            alertBox.innerHTML = '<i class="fas fa-circle-exclamation"></i> Không xác định được sản phẩm cần đánh giá!';
        }
        return;
    }

    if (!content) {
        if (alertBox) {
            alertBox.style.display = 'block';
            alertBox.style.background = '#fef2f2';
            alertBox.style.color = '#991b1b';
            alertBox.style.border = '1px solid #fecaca';
            alertBox.innerHTML = '<i class="fas fa-circle-exclamation"></i> Vui lòng nhập nội dung đánh giá (không chỉ chứa khoảng trắng).';
        }
        return;
    }

    if (reviewImageUploadingCount > 0) {
        if (alertBox) {
            alertBox.style.display = 'block';
            alertBox.style.background = '#fffbeb';
            alertBox.style.color = '#92400e';
            alertBox.style.border = '1px solid #fde68a';
            alertBox.innerHTML = '<i class="fas fa-spinner fa-spin"></i> Ảnh đang được tải lên, vui lòng đợi một lát rồi bấm gửi lại...';
        }
        return;
    }

    if (btnSubmit) {
        btnSubmit.disabled = true;
        btnSubmit.innerHTML = '<i class="fas fa-spinner fa-spin"></i> Đang gửi...';
    }

    const formData = new URLSearchParams();
    formData.append('bookId', bookId);
    formData.append('rating', rating);
    formData.append('content', content);
    if (selectedReviewImages.length > 0) {
        formData.append('images', selectedReviewImages.join('|'));
    }
    if (orderId) formData.append('orderId', orderId);

    fetch('/api/reviews', {
        method: 'POST',
        headers: {
            'Content-Type': 'application/x-www-form-urlencoded; charset=UTF-8'
        },
        body: formData.toString()
    })
    .then(res => res.json())
    .then(data => {
        if (btnSubmit) {
            btnSubmit.disabled = false;
            btnSubmit.innerHTML = '<i class="fas fa-paper-plane"></i> Gửi đánh giá';
        }

        if (data.blocked || !data.success) {
            if (alertBox) {
                alertBox.style.display = 'block';
                alertBox.style.background = '#fff1f2';
                alertBox.style.color = '#be123c';
                alertBox.style.border = '1px solid #fecdd3';
                alertBox.innerHTML = `<i class="fas fa-shield-cat" style="font-size:16px; margin-right:6px;"></i> ${escapeHtml(data.message)}`;
            }
            if (data.alreadyReviewed) {
                checkReviewEligibility(bookId);
            }
        } else {
            selectedReviewImages = [];
            renderReviewImagePreviews();
            closeReviewModal();
            showToast(`✅ ${data.message || 'Đánh giá của bạn đã được gửi thành công.'}`);
            loadBookReviews(bookId);
            checkReviewEligibility(bookId);
        }
    })
    .catch(err => {
        console.error("Lỗi gửi đánh giá:", err);
        if (btnSubmit) {
            btnSubmit.disabled = false;
            btnSubmit.innerHTML = '<i class="fas fa-paper-plane"></i> Gửi đánh giá';
        }
        if (alertBox) {
            alertBox.style.display = 'block';
            alertBox.style.background = '#fef2f2';
            alertBox.style.color = '#991b1b';
            alertBox.style.border = '1px solid #fecaca';
            alertBox.innerHTML = '<i class="fas fa-circle-exclamation"></i> Đã xảy ra lỗi hệ thống khi kết nối. Vui lòng thử lại sau!';
        }
    });
}

window.initBookReviews = initBookReviews;
window.loadBookReviews = loadBookReviews;
window.checkReviewEligibility = checkReviewEligibility;
window.openReviewModal = openReviewModal;
window.closeReviewModal = closeReviewModal;
window.selectReviewStar = selectReviewStar;
window.hoverReviewStar = hoverReviewStar;
window.resetReviewStars = resetReviewStars;
window.submitBookReview = submitBookReview;
window.handleReviewImagesSelected = handleReviewImagesSelected;
window.removeReviewImage = removeReviewImage;
window.openReviewImageLightbox = openReviewImageLightbox;

document.addEventListener('DOMContentLoaded', () => {
    initBookReviews();
});


/* ==========================================================================
   DANH SÁCH YÊU THÍCH (WISHLIST) - lưu trong localStorage
   ========================================================================== */
function wlGetStorageKey() {
    return typeof getWishlistStorageKey === 'function' ? getWishlistStorageKey() : 'bookora_wishlist';
}

function wlGet() {
    if (!isUserLoggedIn()) return [];
    try { return JSON.parse(localStorage.getItem(wlGetStorageKey())) || []; } catch (e) { return []; }
}
function wlSave(list, user) {
    if (!isUserLoggedIn() && !user) return;
    const key = user ? getWishlistStorageKey(user) : wlGetStorageKey();
    localStorage.setItem(key, JSON.stringify(list));
}
function wlHas(id) {
    if (!isUserLoggedIn()) return false;
    return wlGet().some(b => String(b.id) === String(id));
}
function wlEsc(s) {
    return String(s == null ? '' : s).replace(/&/g, '&amp;').replace(/</g, '&lt;')
        .replace(/>/g, '&gt;').replace(/"/g, '&quot;');
}

function wlReadCard(card) {
    const q = sel => card.querySelector(sel);
    const rawId = card.getAttribute('data-id');
    const parsedId = parseInt(rawId, 10);
    const bookId = !isNaN(parsedId) && parsedId > 0 ? parsedId : rawId;
    const title = (q('.book-title, .bs-top3-title') || {}).textContent || card.getAttribute('data-title') || '';
    const imgEl = q('img.book-cover, .bs-top3-cover-wrap img, img');
    const image = (imgEl || {}).src || card.getAttribute('data-image') || '';
    const priceEl = q('.price-current, .bs-top3-price, .detail-price-red');
    const price = (priceEl || {}).textContent ? priceEl.textContent.trim() : '';
    return {
        id: bookId,
        bookId: bookId,
        title: title.trim(),
        image: image,
        price: price
    };
}

function wlToggle(book) {
    if (!isUserLoggedIn()) {
        promptLoginRequired('lưu sách vào danh sách yêu thích');
        return false;
    }
    const bookId = parseInt(book.id || book.bookId, 10) || book.id;
    let list = wlGet();
    const idx = list.findIndex(b => String(b.id) === String(bookId));
    if (idx >= 0) {
        list.splice(idx, 1);
    } else {
        list.push({
            id: bookId,
            title: book.title || '',
            image: book.image || '',
            price: book.price || ''
        });
    }
    wlSave(list);
    wlRefreshUI();

    // Đồng bộ với máy chủ theo tài khoản hiện tại
    try {
        fetch('/api/wishlist/toggle', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            credentials: 'include',
            body: JSON.stringify({
                id: bookId,
                bookId: bookId,
                title: book.title,
                image: book.image,
                price: book.price
            })
        }).then(res => {
            if (!res.ok) console.warn('[Bookora] Lỗi đồng bộ yêu thích từ máy chủ:', res.status);
        }).catch(err => console.warn('[Bookora] Lỗi đồng bộ yêu thích:', err));
    } catch (err) {}

    return idx < 0;
}

function wlRefreshUI() {
    const wlWrapper = document.getElementById('wishlistDropdownWrapper');
    if (wlWrapper) wlWrapper.style.display = '';

    const list = isUserLoggedIn() ? wlGet() : [];
    document.querySelectorAll('.btn-wishlist-heart, .btn-detail-wishlist').forEach(btn => {
        const active = isUserLoggedIn() && wlHas(btn.getAttribute('data-id'));
        btn.classList.toggle('active', active);
        const icon = btn.querySelector('i');
        if (icon) icon.className = (active ? 'fas' : 'far') + ' fa-heart';
        btn.title = active ? 'Bỏ khỏi danh sách yêu thích' : 'Thêm vào danh sách yêu thích';
    });
    const badge = document.getElementById('wishlistBadge');
    if (badge) {
        badge.textContent = list.length;
        badge.style.display = (isUserLoggedIn() && list.length > 0) ? 'flex' : 'none';
    }
    const toggle = document.getElementById('btnWishlistToggle');
    if (toggle) toggle.classList.toggle('has-items', isUserLoggedIn() && list.length > 0);
    renderWishlistPopover();
}

function renderWishlistPopover() {
    const box = document.getElementById('wishlistItems');
    if (!box) return;
    const list = isUserLoggedIn() ? wlGet() : [];
    if (!list.length) {
        box.innerHTML = `
            <div class="wishlist-empty">
                <i class="far fa-heart"></i>
                Chưa có cuốn sách yêu thích nào.<br>
                ${!isUserLoggedIn() 
                    ? '<span style="font-size: 12px; color: #64748b; display: inline-block; margin-top: 6px;">Vui lòng <a href="login" style="color: #e05828; font-weight: 700;">đăng nhập</a> để lưu sách yêu thích nhé!</span>' 
                    : '<span style="font-size: 12px; color: #64748b;">Bấm vào hình trái tim trên sách để lưu lại nhé!</span>'}
            </div>`;
        return;
    }
    box.innerHTML = list.map(b => `
        <div class="wishlist-item">
            <img src="${wlEsc(b.image)}" alt="${wlEsc(b.title)}" onclick="goToBookDetail(${parseInt(b.id)})" onerror="this.src='https://images.unsplash.com/photo-1544947950-fa07a98d237f?w=200';">
            <div class="wishlist-item-info" onclick="goToBookDetail(${parseInt(b.id)})">
                <div class="wishlist-item-title">${wlEsc(b.title)}</div>
                <div class="wishlist-item-price">${wlEsc(b.price)}</div>
            </div>
            <div class="wishlist-item-actions">
                <button type="button" title="Thêm vào giỏ" onclick="addToCart(${parseInt(b.id)}, event)"><i class="fas fa-cart-plus"></i></button>
                <button type="button" class="wl-remove" title="Xóa khỏi yêu thích" onclick="wlRemove('${wlEsc(b.id)}', event)"><i class="fas fa-trash"></i></button>
            </div>
        </div>`).join('');
}

function wlRemove(id, e) {
    if (e) e.stopPropagation();
    const bookId = parseInt(id, 10) || id;
    wlSave(wlGet().filter(b => String(b.id) !== String(bookId)));
    wlRefreshUI();

    // Đồng bộ xóa với máy chủ
    try {
        fetch('/api/wishlist/remove', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            credentials: 'include',
            body: JSON.stringify({ id: bookId, bookId: bookId })
        }).catch(err => console.warn('[Bookora] Lỗi đồng bộ xóa yêu thích:', err));
    } catch (err) {}
}

function toggleWishlistPopover(e) {
    if (e) {
        if (typeof e.preventDefault === 'function') e.preventDefault();
        if (typeof e.stopPropagation === 'function') e.stopPropagation();
    }
    const pop = document.getElementById('wishlistPopover');
    if (!pop) return;
    const cartPop = document.getElementById('cartPopover');
    if (cartPop) cartPop.classList.remove('show', 'active', 'open');
    const userMenu = document.getElementById('userMenuDropdown');
    if (userMenu) userMenu.classList.remove('show');
    pop.classList.toggle('show');
}

function openWishlistFromMenu(e) {
    if (e) {
        if (typeof e.preventDefault === 'function') e.preventDefault();
        if (typeof e.stopPropagation === 'function') e.stopPropagation();
    }
    const userMenu = document.getElementById('userMenuDropdown');
    if (userMenu) userMenu.classList.remove('show');
    const cartPop = document.getElementById('cartPopover');
    if (cartPop) cartPop.classList.remove('show', 'active', 'open');
    const pop = document.getElementById('wishlistPopover');
    if (pop) {
        pop.classList.add('show');
    }
    if (window.scrollY > 200) {
        window.scrollTo({ top: 0, behavior: 'smooth' });
    }
}

function wlInjectHeader() {
    if (document.getElementById('wishlistDropdownWrapper')) return;
    const cartWrap = document.getElementById('cartDropdownWrapper');
    if (!cartWrap || !cartWrap.parentNode) return;
    const wrap = document.createElement('div');
    wrap.className = 'wishlist-dropdown-wrapper';
    wrap.id = 'wishlistDropdownWrapper';
    wrap.innerHTML = `
        <button type="button" class="btn-cart-toggle btn-wishlist-toggle" id="btnWishlistToggle" title="Danh sách yêu thích" onclick="toggleWishlistPopover(event)">
            <i class="fas fa-heart"></i>
            <span class="cart-badge wishlist-badge" id="wishlistBadge" style="display: none;">0</span>
        </button>
        <div class="wishlist-popover" id="wishlistPopover" onclick="event.stopPropagation()">
            <div class="wishlist-popover-caret"></div>
            <div class="wishlist-popover-title"><i class="fas fa-heart"></i> Danh sách yêu thích</div>
            <div class="wishlist-items" id="wishlistItems"></div>
        </div>`;
    cartWrap.parentNode.insertBefore(wrap, cartWrap);
}

function wlInjectHearts(root) {
    let injected = 0;
    (root || document).querySelectorAll('.book-card[data-id]').forEach(card => {
        const wrap = card.querySelector('.book-cover-wrap');
        if (!wrap || wrap.querySelector('.btn-wishlist-heart')) return;
        const id = card.getAttribute('data-id');
        const btn = document.createElement('button');
        btn.type = 'button';
        btn.className = 'btn-wishlist-heart';
        btn.setAttribute('data-id', id);
        btn.innerHTML = '<i class="far fa-heart"></i>';
        btn.addEventListener('click', ev => {
            ev.stopPropagation();
            if (!isUserLoggedIn()) {
                promptLoginRequired('lưu sách vào danh sách yêu thích');
                return;
            }
            wlToggle(wlReadCard(card));
        });
        wrap.appendChild(btn);
        injected++;
    });
    const info = document.querySelector('.detail-info-column[data-id]');
    const actions = document.querySelector('.product-detail-actions');
    if (info && actions && !actions.querySelector('.btn-detail-wishlist')) {
        const id = info.getAttribute('data-id');
        const btn = document.createElement('button');
        btn.type = 'button';
        btn.className = 'btn-detail-wishlist';
        btn.setAttribute('data-id', id);
        btn.innerHTML = '<i class="far fa-heart"></i>';
        btn.addEventListener('click', () => {
            if (!isUserLoggedIn()) {
                promptLoginRequired('lưu sách vào danh sách yêu thích');
                return;
            }
            const imgEl = document.getElementById('detailBookImage');
            const priceEl = document.querySelector('.detail-price-red');
            const bookId = parseInt(id, 10) || id;
            wlToggle({
                id: bookId,
                bookId: bookId,
                title: info.getAttribute('data-title') || '',
                image: imgEl ? imgEl.src : (info.getAttribute('data-image') || ''),
                price: priceEl ? priceEl.textContent.trim() : ''
            });
        });
        actions.appendChild(btn);
        injected++;
    }
    return injected;
}

function initWishlist() {
    wlInjectHeader();
    wlInjectHearts();
    wlRefreshUI();
    document.addEventListener('click', () => {
        const pop = document.getElementById('wishlistPopover');
        if (pop) pop.classList.remove('show');
    });
    let timer = null;
    new MutationObserver(() => {
        clearTimeout(timer);
        timer = setTimeout(() => { if (wlInjectHearts() > 0) wlRefreshUI(); }, 60);
    }).observe(document.body, { childList: true, subtree: true });
}

function toggleWishlist(bookId, e) {
    if (e && e.stopPropagation) e.stopPropagation();
    if (!isUserLoggedIn()) {
        promptLoginRequired('lưu sách vào danh sách yêu thích');
        return false;
    }
    const id = parseInt(bookId, 10);
    if (!id || id <= 0) return false;

    let bookObj = null;
    const card = document.querySelector(`.book-card[data-id="${id}"], .bs-top3-card[data-id="${id}"], [data-id="${id}"]`);
    if (card && typeof wlReadCard === 'function') {
        bookObj = wlReadCard(card);
    }
    if (!bookObj || !bookObj.title) {
        if (Array.isArray(window.allBooksData)) {
            const found = window.allBooksData.find(b => b.id === id);
            if (found) {
                bookObj = {
                    id: found.id,
                    bookId: found.id,
                    title: found.title,
                    image: found.image,
                    price: found.formattedPrice || found.price
                };
            }
        }
    }
    if (!bookObj) {
        bookObj = { id: id, bookId: id };
    }
    return wlToggle(bookObj);
}

window.toggleWishlist = toggleWishlist;
window.toggleWishlistPopover = toggleWishlistPopover;
window.openWishlistFromMenu = openWishlistFromMenu;
window.wlRemove = wlRemove;
window.wlHas = wlHas;
window.wlToggle = wlToggle;
window.wlRefreshUI = wlRefreshUI;
window.wlGet = wlGet;

document.addEventListener('DOMContentLoaded', initWishlist);
