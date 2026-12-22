/**
 * Bookora Checkout & Payment Logic - JS
 * Xử lý toàn bộ luồng nghiệp vụ Đặt hàng & Thanh toán
 */

let checkoutState = {
    user: null,
    addresses: [],
    selectedAddressId: null,
    paymentMethod: 'COD',
    allVouchers: [],
    appliedProductVoucher: null,
    appliedShippingVoucher: null,
    productDiscountAmount: 0,
    shippingDiscountAmount: 0,
    appliedVoucher: null,
    discountAmount: 0,
    shippingFee: 30000,
    subtotal: 0,
    grandTotal: 0,
    cartItems: [],
    isBuyNow: false,
    isSubmitting: false,
    onlineTimerInterval: null
};

document.addEventListener('DOMContentLoaded', async () => {
    // 1. Tải thông tin tài khoản, danh sách địa chỉ, voucher từ Backend
    await loadCheckoutInfo();

    // 2. Lấy dữ liệu giỏ hàng hoặc Mua ngay
    await loadCartForCheckout();

    // 3. Khởi tạo ghi chú đơn hàng từ localStorage nếu có
    const noteKey = typeof getOrderNoteStorageKey === 'function' ? getOrderNoteStorageKey() : 'bookstore_order_note';
    const savedNote = localStorage.getItem(noteKey);
    if (savedNote && document.getElementById('orderNoteInput')) {
        document.getElementById('orderNoteInput').value = savedNote;
    }

    // 4. Lắng nghe phím Enter trên ô nhập voucher dùng chung
    const unifiedInput = document.getElementById('unifiedVoucherInput');
    if (unifiedInput) {
        unifiedInput.addEventListener('keydown', (e) => {
            if (e.key === 'Enter') {
                e.preventDefault();
                applyUnifiedVoucher();
            }
        });
    }
});

/**
 * Tải sản phẩm từ giỏ hàng hoặc chế độ Mua Ngay để phục vụ đặt hàng
 */
async function loadCartForCheckout() {
    const urlParams = new URLSearchParams(window.location.search);
    const isBuyNow = urlParams.get('buyNow') === 'true';
    checkoutState.isBuyNow = isBuyNow;

    if (isBuyNow) {
        const bookIdParam = parseInt(urlParams.get('bookId')) || null;
        const quantityParam = parseInt(urlParams.get('quantity')) || 1;

        let buyItem = null;
        try {
            const raw = sessionStorage.getItem('bookstore_buy_now');
            if (raw) {
                const parsed = JSON.parse(raw);
                if (!bookIdParam || parsed.id == bookIdParam) {
                    buyItem = parsed;
                }
            }
        } catch (e) {}

        if (buyItem) {
            buyItem.quantity = quantityParam > 0 ? quantityParam : (buyItem.quantity || 1);
            checkoutState.cartItems = [buyItem];
        } else if (bookIdParam) {
            try {
                const res = await fetch(`/api/books?id=${bookIdParam}`);
                const books = await res.json();
                if (Array.isArray(books) && books.length > 0) {
                    const b = books[0];
                    buyItem = {
                        id: b.id,
                        code: b.code,
                        title: b.title,
                        author: b.author,
                        publisher: b.publisher,
                        category: b.category,
                        price: b.price,
                        formattedPrice: b.formattedPrice,
                        image: b.image,
                        quantity: quantityParam
                    };
                    checkoutState.cartItems = [buyItem];
                    sessionStorage.setItem('bookstore_buy_now', JSON.stringify(buyItem));
                }
            } catch (e) {
                console.error('Lỗi khi tải thông tin sách mua ngay:', e);
            }
        }

        if (!checkoutState.cartItems || checkoutState.cartItems.length === 0) {
            renderEmptyBuyNowNotice();
            return;
        }

        // Cập nhật giao diện chuyên biệt cho chế độ Mua Ngay
        updateBuyNowUI(checkoutState.cartItems[0]);

        renderSummaryItems();
        calculateTotals();
        return;
    }

    try {
        const cartKey = typeof getCartStorageKey === 'function' ? getCartStorageKey() : 'bookstore_cart';
        const raw = localStorage.getItem(cartKey);
        checkoutState.cartItems = raw ? JSON.parse(raw) : [];
        if (Array.isArray(checkoutState.cartItems)) {
            let changed = false;
            checkoutState.cartItems.forEach(item => {
                if (item.image && (item.image.includes('1532012164546') || item.id == 3)) {
                    item.image = 'https://images.unsplash.com/photo-1498050108023-c5249f4df085?w=500';
                    changed = true;
                } else if (item.image && (item.image.includes('1507842229450') || item.id == 21)) {
                    item.image = 'https://images.unsplash.com/photo-1589829085413-56de8ae18c73?w=500';
                    changed = true;
                }
            });
            if (changed) {
                try { localStorage.setItem(cartKey, JSON.stringify(checkoutState.cartItems)); } catch(e){}
            }
        }
    } catch (e) {
        checkoutState.cartItems = [];
    }

    if (!checkoutState.cartItems || checkoutState.cartItems.length === 0) {
        renderEmptyCartNotice();
        return;
    }

    renderSummaryItems();
    calculateTotals();
}

/**
 * Tải thông tin người dùng, địa chỉ và phương thức thanh toán từ Backend
 */
async function loadCheckoutInfo() {
    try {
        const res = await fetch('/api/checkout/info');
        if (res.status === 401) {
            window.location.href = '/login?redirect=/checkout&require_login=true';
            return;
        }

        const data = await res.json();
        if (data && data.success) {
            checkoutState.user = data.user;
            checkoutState.addresses = data.addresses || [];
            checkoutState.allVouchers = data.vouchers || [];
            renderAddressList();
            renderVoucherLists();

            // Nếu tài khoản chưa có địa chỉ và số điện thoại nhận hàng, hiện thông báo và mở form nhập
            if (!checkoutState.addresses || checkoutState.addresses.length === 0) {
                showCheckoutAlert('<strong><i class="fas fa-circle-info"></i> Bạn chưa có thông tin nhận hàng!</strong> Vui lòng cung cấp số điện thoại và địa chỉ nhận hàng để hoàn tất đơn hàng.', 'warning');
                setTimeout(() => {
                    openAddAddressModal();
                }, 300);
            }
        } else {
            showCheckoutAlert(data.message || 'Không thể tải thông tin đặt hàng.', 'danger');
        }
    } catch (e) {
        console.error('Lỗi tải thông tin checkout:', e);
        showCheckoutAlert('Lỗi kết nối tới máy chủ khi tải thông tin tài khoản!', 'danger');
    }
}

/**
 * Hiển thị danh sách địa chỉ (Bảng DIA_CHI)
 * Chỉ hiển thị địa chỉ thuộc tài khoản đang đăng nhập
 */
function renderAddressList() {
    const container = document.getElementById('addressListContainer');
    if (!container) return;

    if (!checkoutState.addresses || checkoutState.addresses.length === 0) {
        container.innerHTML = `
            <div class="address-empty-box">
                <i class="fas fa-location-crosshairs"></i>
                <p>Bạn chưa lưu địa chỉ nhận hàng và số điện thoại nào cho tài khoản này.</p>
                <button type="button" class="btn-add-first-address" onclick="openAddAddressModal()">
                    <i class="fas fa-plus"></i> Thêm địa chỉ nhận hàng ngay
                </button>
            </div>
        `;
        checkoutState.selectedAddressId = null;
        return;
    }

    // Tìm địa chỉ mặc định hoặc địa chỉ đầu tiên
    let defaultAddr = checkoutState.addresses.find(a => a.isDefault);
    if (!defaultAddr && checkoutState.addresses.length > 0) {
        defaultAddr = checkoutState.addresses[0];
    }
    checkoutState.selectedAddressId = defaultAddr ? defaultAddr.id : null;

    container.innerHTML = checkoutState.addresses.map(addr => {
        const isChecked = addr.id === checkoutState.selectedAddressId ? 'checked' : '';
        const activeClass = addr.id === checkoutState.selectedAddressId ? 'active' : '';
        const defaultBadge = addr.isDefault ? '<span class="badge-default-addr">Mặc định</span>' : '';

        return `
            <div class="address-card-item ${activeClass}" id="addrCard_${addr.id}" onclick="selectAddress(${addr.id})">
                <input type="radio" name="selectedAddress" value="${addr.id}" ${isChecked} tabindex="-1">
                <div class="addr-card-content">
                    <div class="addr-header-row">
                        <strong class="addr-recipient-name">${escapeHtml(addr.recipientName)}</strong>
                        <span class="addr-phone"><i class="fas fa-phone"></i> ${escapeHtml(addr.phone)}</span>
                        ${defaultBadge}
                        <button type="button" class="btn-edit-addr" onclick="event.stopPropagation(); openEditAddressModal(${addr.id})" title="Chỉnh sửa địa chỉ này">
                            <i class="fas fa-pen-to-square"></i> Sửa
                        </button>
                    </div>
                    <div class="addr-full-text">
                        <i class="fas fa-map-pin"></i> ${escapeHtml(addr.fullAddress)}
                    </div>
                </div>
                <div class="addr-check-indicator"><i class="fas fa-circle-check"></i></div>
            </div>
        `;
    }).join('');
}

/**
 * Chọn địa chỉ nhận hàng
 */
function selectAddress(addressId) {
    checkoutState.selectedAddressId = addressId;
    document.querySelectorAll('.address-card-item').forEach(el => el.classList.remove('active'));
    const target = document.getElementById(`addrCard_${addressId}`);
    if (target) {
        target.classList.add('active');
        const radio = target.querySelector('input[type="radio"]');
        if (radio) radio.checked = true;
    }
}

/**
 * Hiển thị tóm tắt sản phẩm trong giỏ hàng
 */
function renderSummaryItems() {
    const container = document.getElementById('summaryItemsList');
    const countEl = document.getElementById('summaryItemCount');
    if (!container) return;

    const totalQty = checkoutState.cartItems.reduce((sum, it) => sum + (it.quantity || 1), 0);
    if (countEl) countEl.textContent = totalQty;

    container.innerHTML = checkoutState.cartItems.map(item => {
        const itemPrice = item.price || 0;
        const itemSubtotal = itemPrice * (item.quantity || 1);
        let imgSrc = item.image;
        if (!imgSrc || imgSrc.includes('1532012164546') || item.id == 3) {
            imgSrc = 'https://images.unsplash.com/photo-1498050108023-c5249f4df085?w=500';
        } else if (imgSrc.includes('1507842229450') || item.id == 21) {
            imgSrc = 'https://images.unsplash.com/photo-1589829085413-56de8ae18c73?w=500';
        }
        return `
            <div class="summary-item-row">
                <img src="${escapeHtml(imgSrc)}" class="summary-item-thumb" alt="${escapeHtml(item.title)}"
                     onerror="this.onerror=null; this.src='https://images.unsplash.com/photo-1544947950-fa07a98d237f?w=100';">
                <div class="summary-item-info">
                    <h5 class="summary-item-title" title="${escapeHtml(item.title)}">${escapeHtml(item.title)}</h5>
                    <div class="summary-item-meta">
                        <span class="summary-item-price">${formatVNCurrency(itemPrice)}</span>
                        <span class="summary-item-qty">x ${item.quantity}</span>
                    </div>
                </div>
                <div class="summary-item-total">${formatVNCurrency(itemSubtotal)}</div>
            </div>
        `;
    }).join('');
}

/**
 * Tính toán tổng tiền theo quy tắc nghiệp vụ
 * Subtotal, Phí vận chuyển (Freeship từ 250k hoặc voucher vận chuyển), Giảm giá voucher kép, Tổng thanh toán
 */
function calculateTotals() {
    const subtotal = checkoutState.cartItems.reduce((sum, it) => sum + ((it.price || 0) * (it.quantity || 1)), 0);
    checkoutState.subtotal = subtotal;

    // Phí vận chuyển tiêu chuẩn là 30.000đ (miễn phí tự động nếu subtotal >= 250.000đ)
    let baseShippingFee = subtotal >= 250000 ? 0 : 30000;

    // Giảm phí vận chuyển từ voucher vận chuyển:
    let shippingDiscount = 0;
    if (checkoutState.appliedShippingVoucher) {
        shippingDiscount = Math.min(baseShippingFee, checkoutState.shippingDiscountAmount !== undefined ? checkoutState.shippingDiscountAmount : baseShippingFee);
    }
    const finalShippingFee = Math.max(0, baseShippingFee - shippingDiscount);
    checkoutState.shippingFee = finalShippingFee;

    // Giảm giá sản phẩm từ voucher sản phẩm:
    let productDiscount = 0;
    if (checkoutState.appliedProductVoucher) {
        productDiscount = Math.min(subtotal, checkoutState.productDiscountAmount || 0);
    }

    // Tổng chiết khấu đơn hàng
    const totalDiscount = productDiscount + shippingDiscount;
    checkoutState.discountAmount = totalDiscount;
    checkoutState.grandTotal = Math.max(0, subtotal - productDiscount + finalShippingFee);

    // Cập nhật DOM
    const subtotalEl = document.getElementById('priceSubtotal');
    const shippingEl = document.getElementById('priceShipping');
    const prodDiscountRow = document.getElementById('priceProductDiscountRow');
    const prodDiscountEl = document.getElementById('priceProductDiscount');
    const prodDiscountTag = document.getElementById('tagProductDiscountCode');
    const shipDiscountRow = document.getElementById('priceShippingDiscountRow');
    const shipDiscountEl = document.getElementById('priceShippingDiscount');
    const shipDiscountTag = document.getElementById('tagShippingDiscountCode');
    const discountRow = document.getElementById('priceDiscountRow');
    const discountEl = document.getElementById('priceDiscount');
    const grandTotalEl = document.getElementById('priceGrandTotal');
    const savingsBanner = document.getElementById('savingsCongratsBanner');
    const savingsAmountEl = document.getElementById('savingsTotalAmount');

    if (subtotalEl) subtotalEl.textContent = formatVNCurrency(subtotal);

    if (shippingEl) {
        if (baseShippingFee === 0) {
            shippingEl.textContent = 'Miễn phí (Freeship > 250k)';
        } else {
            shippingEl.textContent = formatVNCurrency(baseShippingFee);
        }
    }

    // Dòng giảm giá sản phẩm
    if (prodDiscountRow) {
        if (productDiscount > 0 && checkoutState.appliedProductVoucher) {
            prodDiscountRow.style.display = 'flex';
            if (prodDiscountEl) prodDiscountEl.textContent = '-' + formatVNCurrency(productDiscount);
            if (prodDiscountTag) prodDiscountTag.textContent = checkoutState.appliedProductVoucher.code;
        } else {
            prodDiscountRow.style.display = 'none';
        }
    }

    // Dòng giảm phí vận chuyển
    if (shipDiscountRow) {
        if (shippingDiscount > 0 && checkoutState.appliedShippingVoucher) {
            shipDiscountRow.style.display = 'flex';
            if (shipDiscountEl) shipDiscountEl.textContent = '-' + formatVNCurrency(shippingDiscount);
            if (shipDiscountTag) shipDiscountTag.textContent = checkoutState.appliedShippingVoucher.code;
        } else {
            shipDiscountRow.style.display = 'none';
        }
    }

    // Dòng tổng chiết khấu chung
    if (discountRow) {
        if (totalDiscount > 0) {
            discountRow.style.display = 'flex';
            if (discountEl) discountEl.textContent = '-' + formatVNCurrency(totalDiscount);
        } else {
            discountRow.style.display = 'none';
        }
    }

    if (grandTotalEl) grandTotalEl.textContent = formatVNCurrency(checkoutState.grandTotal);

    // Banner chúc mừng tiết kiệm
    if (savingsBanner) {
        if (totalDiscount > 0) {
            savingsBanner.style.display = 'flex';
            if (savingsAmountEl) savingsAmountEl.textContent = formatVNCurrency(totalDiscount);
        } else {
            savingsBanner.style.display = 'none';
        }
    }

    // Tự động làm mới danh sách gợi ý voucher theo subtotal mới
    renderVoucherLists();
}

/**
 * Đổi phương thức thanh toán
 */
function onPaymentMethodChange(method) {
    checkoutState.paymentMethod = method;
    document.querySelectorAll('.payment-method-card').forEach(c => c.classList.remove('active'));
    if (method === 'COD') {
        const c = document.getElementById('pmCardCod');
        if (c) c.classList.add('active');
    } else {
        const c = document.getElementById('pmCardOnline');
        if (c) c.classList.add('active');
    }
}

/**
 * Kiểm tra xem một voucher có thuộc loại vận chuyển (Freeship) hay không
 */
function isShippingVoucher(v) {
    if (!v) return false;
    if (v.category === 'SHIPPING' || v.voucherType === 'SHIPPING') return true;
    const code = (v.code || '').toUpperCase();
    const title = (v.title || '').toLowerCase();
    const desc = (v.description || '').toLowerCase();
    return code.startsWith('FREESHIP') || code.startsWith('SHIP') ||
           title.includes('vận chuyển') || title.includes('freeship') || title.includes('giao hàng') ||
           desc.includes('vận chuyển') || desc.includes('freeship') || desc.includes('giao hàng');
}

/**
 * Thuật toán tính toán số tiền giảm thực tế & sắp xếp mã hời nhất lên đầu
 */
function getSortedVouchers(category) {
    const isShip = (category === 'SHIPPING');
    const list = (checkoutState.allVouchers || []).filter(v => isShip ? isShippingVoucher(v) : !isShippingVoucher(v));
    const subtotal = checkoutState.subtotal || 0;
    const baseShipFee = subtotal >= 250000 ? 0 : 30000;

    const evaluated = list.map(v => {
        const minOrder = Number(v.minOrderAmount ?? v.minOrderValue ?? v.minOrder ?? 0);
        const maxOrder = Number(v.maxOrderAmount ?? v.maxOrder ?? 0);
        const maxDiscount = Number(v.maxDiscountAmount ?? v.maxDiscount ?? 0);
        const tooLow = minOrder > 0 && subtotal < minOrder;
        const tooHigh = maxOrder > 0 && subtotal > maxOrder;
        const eligible = !tooLow && !tooHigh;
        const missingAmount = tooLow ? Math.max(0, minOrder - subtotal) : 0;
        const excessAmount = tooHigh ? Math.max(0, subtotal - maxOrder) : 0;
        let actualDiscount = 0;

        if (isShip) {
            // Freeship / vận chuyển: chỉ tính giảm thực tế nếu đang có phí vận chuyển (> 0)
            if (baseShipFee > 0) {
                if (v.discountType === 'PERCENT') {
                    const discountVal = baseShipFee * ((v.discountValue || 100) / 100);
                    actualDiscount = maxDiscount > 0 ? Math.min(discountVal, maxDiscount) : discountVal;
                } else {
                    actualDiscount = Math.min(baseShipFee, v.discountValue || 30000);
                }
            } else {
                actualDiscount = 0;
            }
        } else {
            // Sản phẩm:
            if (v.discountType === 'PERCENT') {
                const calc = subtotal * ((v.discountValue || 0) / 100);
                actualDiscount = maxDiscount > 0 ? Math.min(calc, maxDiscount) : calc;
            } else {
                actualDiscount = Math.min(subtotal, v.discountValue || 0);
            }
        }

        return {
            ...v,
            minOrder: minOrder,
            maxOrder: maxOrder,
            maxDiscount: maxDiscount,
            tooLow: tooLow,
            tooHigh: tooHigh,
            eligible: eligible,
            missingAmount: missingAmount,
            excessAmount: excessAmount,
            actualDiscount: actualDiscount
        };
    });

    // Sắp xếp:
    // 1. Đủ điều kiện trước, Chưa đủ điều kiện sau
    // 2. Trong nhóm đủ điều kiện: SẮP XẾP MÃ HỜI NHẤT (actualDiscount cao nhất) LÊN ĐẦU TIÊN
    // 3. Trong nhóm chưa đủ: Xếp theo thiếu ít tiền nhất lên trước
    evaluated.sort((a, b) => {
        if (a.eligible && !b.eligible) return -1;
        if (!a.eligible && b.eligible) return 1;
        if (a.eligible && b.eligible) {
            if (b.actualDiscount !== a.actualDiscount) {
                return b.actualDiscount - a.actualDiscount; // Mã hời nhất lên đầu!
            }
            return (b.discountValue || 0) - (a.discountValue || 0);
        }
        const diffA = a.tooLow ? a.missingAmount : a.excessAmount;
        const diffB = b.tooLow ? b.missingAmount : b.excessAmount;
        return diffA - diffB;
    });

    // Đánh dấu mã hời nhất (phần tử đầu tiên nếu eligible và actualDiscount > 0)
    let bestFound = false;
    evaluated.forEach((item) => {
        if (!bestFound && item.eligible && item.actualDiscount > 0) {
            item.isBest = true;
            bestFound = true;
        } else {
            item.isBest = false;
        }
    });

    return evaluated;
}

/**
 * Render danh sách voucher cho cả 2 khu vực: Sản Phẩm & Vận Chuyển
 */
function renderVoucherLists() {
    const productListEl = document.getElementById('productVoucherList');
    const shippingListEl = document.getElementById('shippingVoucherList');

    if (productListEl) {
        const sortedProducts = getSortedVouchers('PRODUCT');
        if (sortedProducts.length === 0) {
            productListEl.innerHTML = '<div style="font-size: 12px; color: #94a3b8; text-align: center; padding: 12px;">Không có mã giảm giá sản phẩm nào khả dụng.</div>';
        } else {
            productListEl.innerHTML = sortedProducts.map(v => renderVoucherItemCard(v, 'PRODUCT')).join('');
        }
    }

    if (shippingListEl) {
        const sortedShipping = getSortedVouchers('SHIPPING');
        if (sortedShipping.length === 0) {
            shippingListEl.innerHTML = '<div style="font-size: 12px; color: #94a3b8; text-align: center; padding: 12px;">Không có mã vận chuyển nào khả dụng.</div>';
        } else {
            shippingListEl.innerHTML = sortedShipping.map(v => renderVoucherItemCard(v, 'SHIPPING')).join('');
        }
    }
}

/**
 * Tạo HTML thẻ hiển thị voucher trong danh sách cuộn (Thiết kế tinh gọn, hiện đại)
 */
function renderVoucherItemCard(v, category) {
    const isShip = (category === 'SHIPPING');
    const appliedCode = isShip 
        ? (checkoutState.appliedShippingVoucher ? checkoutState.appliedShippingVoucher.code : '')
        : (checkoutState.appliedProductVoucher ? checkoutState.appliedProductVoucher.code : '');
    const isApplied = (appliedCode === v.code);

    let discountText = '';
    if (v.discountType === 'PERCENT') {
        discountText = `Giảm ${v.discountValue}%` + (v.maxDiscount > 0 ? ` (tối đa ${formatVNCurrency(v.maxDiscount)})` : '');
    } else {
        discountText = `Giảm ${formatVNCurrency(v.discountValue || 30000)}`;
    }

    // Làm sạch tiêu đề tiếng Việt nếu có dấu hỏi do lỗi font trước đó
    let displayTitle = (v.title || '').trim();
    if (!displayTitle || displayTitle.includes('?')) {
        const c = (v.code || '').toUpperCase();
        if (c === 'BTSPN35') displayTitle = 'Ưu đãi đặc biệt giảm 35.000đ';
        else if (c === 'BTSPN25') displayTitle = 'Ưu đãi đặc biệt giảm 25.000đ';
        else if (c === 'BTSPN50') displayTitle = 'Ưu đãi đặc biệt giảm 50.000đ';
        else if (c === 'FREESHIP29K') displayTitle = 'Miễn phí ship 29.000đ';
        else if (c === 'FREESHIP') displayTitle = 'Miễn phí vận chuyển';
        else displayTitle = discountText;
    }

    const bestBadge = v.isBest 
        ? `<span class="vcc-best-pill"><i class="fas fa-crown"></i> Hời nhất (-${formatVNCurrency(v.actualDiscount)})</span>` 
        : '';

    let condHtml = '';
    if (v.tooLow) {
        condHtml = `<span class="vcc-cond-missing"><i class="fas fa-circle-exclamation"></i> Thiếu ${formatVNCurrency(v.missingAmount)} (Đơn từ ${formatVNCurrency(v.minOrder)})</span>`;
    } else if (v.tooHigh) {
        condHtml = `<span class="vcc-cond-missing"><i class="fas fa-circle-exclamation"></i> Chỉ áp dụng đơn tối đa ${formatVNCurrency(v.maxOrder)}</span>`;
    } else if (v.minOrder > 0 && v.maxOrder > 0) {
        condHtml = `<span class="vcc-cond-ok"><i class="fas fa-check"></i> Đơn ${formatVNCurrency(v.minOrder)} - ${formatVNCurrency(v.maxOrder)}</span>`;
    } else if (v.minOrder > 0) {
        condHtml = `<span class="vcc-cond-ok"><i class="fas fa-check"></i> Đơn từ ${formatVNCurrency(v.minOrder)}</span>`;
    } else if (v.maxOrder > 0) {
        condHtml = `<span class="vcc-cond-ok"><i class="fas fa-check"></i> Đơn tối đa ${formatVNCurrency(v.maxOrder)}</span>`;
    } else {
        condHtml = `<span class="vcc-cond-ok"><i class="fas fa-sparkles"></i> Mọi giá trị đơn hàng</span>`;
    }

    let actionBtn = '';
    if (isApplied) {
        actionBtn = `
            <button type="button" class="btn-vcc applied" onclick="event.stopPropagation(); removeSingleVoucher('${category}')" title="Nhấn để hủy dùng mã này">
                <i class="fas fa-check"></i> Đang dùng
            </button>
        `;
    } else if (v.eligible) {
        actionBtn = `
            <button type="button" class="btn-vcc ${isShip ? 'btn-vcc-ship' : 'btn-vcc-prod'}" onclick="event.stopPropagation(); applySingleVoucher('${category}', '${escapeHtml(v.code)}')">
                Áp dụng
            </button>
        `;
    } else {
        const disabledLabel = v.tooHigh ? 'Vượt mức' : 'Chưa đủ';
        const disabledTitle = v.tooHigh
            ? `Đơn hàng vượt mức tối đa ${formatVNCurrency(v.maxOrder)}`
            : `Cần thêm ${formatVNCurrency(v.missingAmount)} để đủ đơn tối thiểu ${formatVNCurrency(v.minOrder)}`;
        actionBtn = `
            <button type="button" class="btn-vcc disabled" disabled onclick="event.stopPropagation()" title="${escapeHtml(disabledTitle)}">
                ${disabledLabel}
            </button>
        `;
    }

    return `
        <div class="voucher-compact-card ${v.isBest ? 'is-best' : ''} ${isApplied ? 'is-applied' : ''} ${!v.eligible ? 'is-ineligible' : ''}" onclick="openVoucherDetailModal('${escapeHtml(v.code)}', '${category}')" title="Nhấn vào mã để xem thông tin chi tiết">
            <div class="vcc-info-col">
                <div class="vcc-row-top">
                    <span class="vcc-code ${isShip ? 'ship-code' : 'prod-code'}">${escapeHtml(v.code)}</span>
                    <span class="vcc-title" title="${escapeHtml(displayTitle)}">${escapeHtml(displayTitle)}</span>
                    <i class="fas fa-circle-info vcc-detail-hint" title="Xem chi tiết mã"></i>
                    ${bestBadge}
                </div>
                <div class="vcc-row-bot">
                    ${condHtml}
                </div>
            </div>
            <div class="vcc-action-col" onclick="event.stopPropagation()">
                ${actionBtn}
            </div>
        </div>
    `;
}

/**
 * Pop-up nhỏ hiển thị đầy đủ thông tin chi tiết của mã giảm giá khi khách hàng nhấn vào mã
 */
function ensureVoucherDetailModal() {
    if (!document.getElementById('voucherDetailModalStyles')) {
        const style = document.createElement('style');
        style.id = 'voucherDetailModalStyles';
        style.textContent = `
            .vd-backdrop { position: fixed; inset: 0; background: rgba(15, 23, 42, 0.52); backdrop-filter: blur(2px); z-index: 10040; display: none; align-items: center; justify-content: center; padding: 16px; }
            .vd-dialog { background: #fff; width: 100%; max-width: 440px; border-radius: 14px; overflow: hidden; box-shadow: 0 20px 44px rgba(15, 23, 42, 0.24); animation: vdPopIn 0.16s ease-out; }
            @keyframes vdPopIn { from { opacity: 0; transform: scale(0.95); } to { opacity: 1; transform: scale(1); } }
            .vd-header { padding: 15px 18px; display: flex; align-items: center; justify-content: space-between; border-bottom: 1px solid #e2e8f0; background: #f8fafc; }
            .vd-header.is-ship { background: linear-gradient(135deg, #f0fdf4 0%, #fff 100%); border-bottom-color: #bbf7d0; }
            .vd-header.is-prod { background: linear-gradient(135deg, #fff7ed 0%, #fff 100%); border-bottom-color: #fed7aa; }
            .vd-code-pill { display: inline-flex; align-items: center; gap: 6px; font-weight: 800; font-size: 14px; letter-spacing: 0.5px; padding: 4px 10px; border-radius: 6px; }
            .vd-code-pill.is-ship { background: #bbf7d0; color: #166534; }
            .vd-code-pill.is-prod { background: #fed7aa; color: #9a3412; }
            .vd-copy-btn { border: 1px solid #cbd5e1; background: #fff; color: #334155; border-radius: 6px; padding: 4px 9px; font-size: 11.5px; font-weight: 600; cursor: pointer; display: inline-flex; align-items: center; gap: 4px; }
            .vd-copy-btn:hover { background: #f1f5f9; }
            .vd-close-btn { border: none; background: transparent; font-size: 20px; color: #64748b; cursor: pointer; line-height: 1; padding: 2px 6px; }
            .vd-body { padding: 16px 18px; }
            .vd-title { margin: 0 0 6px; font-size: 15.5px; font-weight: 800; color: #0f172a; line-height: 1.4; }
            .vd-desc { margin: 0 0 14px; font-size: 13px; color: #475569; line-height: 1.5; }
            .vd-specs { background: #f8fafc; border: 1px solid #e2e8f0; border-radius: 10px; padding: 10px 14px; display: flex; flex-direction: column; gap: 8px; }
            .vd-spec-row { display: flex; justify-content: space-between; align-items: flex-start; gap: 12px; font-size: 12.5px; }
            .vd-spec-lbl { color: #64748b; flex-shrink: 0; }
            .vd-spec-val { color: #0f172a; font-weight: 600; text-align: right; }
            .vd-status-box { margin-top: 12px; padding: 9px 12px; border-radius: 8px; font-size: 12.5px; font-weight: 600; display: flex; align-items: center; gap: 8px; }
            .vd-status-box.ok { background: #ecfdf5; border: 1px solid #a7f3d0; color: #065f46; }
            .vd-status-box.warn { background: #fef2f2; border: 1px solid #fecaca; color: #991b1b; }
            .vd-footer { padding: 12px 18px; background: #f8fafc; border-top: 1px solid #e2e8f0; display: flex; justify-content: flex-end; gap: 8px; }
            .vd-btn-close { padding: 8px 14px; border-radius: 8px; border: 1px solid #cbd5e1; background: #fff; color: #334155; font-size: 13px; font-weight: 600; cursor: pointer; }
            .vd-btn-action { padding: 8px 16px; border-radius: 8px; border: none; color: #fff; font-size: 13px; font-weight: 700; cursor: pointer; display: inline-flex; align-items: center; gap: 6px; }
            .vd-btn-action.prod { background: #ea580c; }
            .vd-btn-action.ship { background: #16a34a; }
            .vd-btn-action.remove { background: #dc2626; }
            .vd-btn-action:disabled { background: #cbd5e1; color: #64748b; cursor: not-allowed; }
        `;
        document.head.appendChild(style);
    }

    if (document.getElementById('checkoutVoucherDetailModal')) return;
    const modal = document.createElement('div');
    modal.id = 'checkoutVoucherDetailModal';
    modal.className = 'vd-backdrop';
    modal.innerHTML = `
        <div class="vd-dialog" role="dialog" aria-modal="true" onclick="event.stopPropagation()">
            <div class="vd-header" id="vdModalHeader">
                <div style="display:flex; align-items:center; gap:8px; flex-wrap:wrap;">
                    <span class="vd-code-pill" id="vdCodePill">CODE</span>
                    <button type="button" class="vd-copy-btn" id="vdCopyCodeBtn"><i class="fas fa-copy"></i> Sao chép</button>
                </div>
                <button type="button" class="vd-close-btn" onclick="closeVoucherDetailModal()" aria-label="Đóng">&times;</button>
            </div>
            <div class="vd-body">
                <div id="vdCategoryTag" style="font-size:11.5px; font-weight:700; margin-bottom:6px; text-transform:uppercase; letter-spacing:0.4px;"></div>
                <h4 class="vd-title" id="vdTitle"></h4>
                <p class="vd-desc" id="vdDesc"></p>
                <div class="vd-specs" id="vdSpecs"></div>
                <div class="vd-status-box" id="vdStatusBox"></div>
            </div>
            <div class="vd-footer">
                <button type="button" class="vd-btn-close" onclick="closeVoucherDetailModal()">Đóng</button>
                <button type="button" class="vd-btn-action" id="vdActionBtn"></button>
            </div>
        </div>
    `;
    modal.addEventListener('click', closeVoucherDetailModal);
    document.addEventListener('keydown', function(e) {
        if (e.key === 'Escape') {
            const el = document.getElementById('checkoutVoucherDetailModal');
            if (el && el.style.display === 'flex') closeVoucherDetailModal();
        }
    });
    document.body.appendChild(modal);
}

function formatVoucherDateVN(dateStr) {
    if (!dateStr || !String(dateStr).trim()) return '';
    const p = String(dateStr).trim().substring(0, 10).split('-');
    if (p.length === 3) return `${p[2]}/${p[1]}/${p[0]}`;
    return dateStr;
}

function getCleanVoucherTitle(v) {
    let displayTitle = (v.title || '').trim();
    if (!displayTitle || displayTitle.includes('?')) {
        const c = (v.code || '').toUpperCase();
        if (c === 'BTSPN35') displayTitle = 'Ưu đãi đặc biệt giảm 35.000đ';
        else if (c === 'BTSPN25') displayTitle = 'Ưu đãi đặc biệt giảm 25.000đ';
        else if (c === 'BTSPN50') displayTitle = 'Ưu đãi đặc biệt giảm 50.000đ';
        else if (c === 'FREESHIP29K') displayTitle = 'Miễn phí vận chuyển 29.000đ';
        else if (c === 'FREESHIP') displayTitle = 'Miễn phí vận chuyển toàn quốc';
        else displayTitle = v.discountType === 'PERCENT'
            ? `Giảm ${v.discountValue}%`
            : `Giảm ${formatVNCurrency(v.discountValue || 0)}`;
    }
    return displayTitle;
}

function openVoucherDetailModal(code, category) {
    if (!code) return;
    ensureVoucherDetailModal();

    const targetCat = category || (isShippingVoucher({ code: code }) ? 'SHIPPING' : 'PRODUCT');
    const evaluatedList = getSortedVouchers(targetCat);
    const v = evaluatedList.find(item => (item.code || '').toUpperCase() === String(code).toUpperCase())
        || (checkoutState.allVouchers || []).find(item => (item.code || '').toUpperCase() === String(code).toUpperCase());

    if (!v) return;

    const isShip = isShippingVoucher(v);
    const catKey = isShip ? 'SHIPPING' : 'PRODUCT';
    const appliedCode = isShip
        ? (checkoutState.appliedShippingVoucher ? checkoutState.appliedShippingVoucher.code : '')
        : (checkoutState.appliedProductVoucher ? checkoutState.appliedProductVoucher.code : '');
    const isApplied = appliedCode === v.code;

    const header = document.getElementById('vdModalHeader');
    header.className = 'vd-header ' + (isShip ? 'is-ship' : 'is-prod');

    const pill = document.getElementById('vdCodePill');
    pill.className = 'vd-code-pill ' + (isShip ? 'is-ship' : 'is-prod');
    pill.innerHTML = `<i class="fas ${isShip ? 'fa-truck-fast' : 'fa-ticket'}"></i> ${escapeHtml(v.code)}`;

    document.getElementById('vdCopyCodeBtn').onclick = function() {
        copyToClipboard(v.code);
    };

    const catTag = document.getElementById('vdCategoryTag');
    catTag.style.color = isShip ? '#15803d' : '#ea580c';
    catTag.textContent = isShip ? 'Mã giảm phí vận chuyển' : 'Mã giảm giá sản phẩm';

    const title = getCleanVoucherTitle(v);
    const desc = (v.description && !v.description.includes('?')) ? v.description : title;
    document.getElementById('vdTitle').textContent = title;
    document.getElementById('vdDesc').textContent = desc;

    const discountText = v.discountType === 'PERCENT'
        ? `Giảm ${v.discountValue || 0}%` + (v.maxDiscount > 0 ? ` (tối đa ${formatVNCurrency(v.maxDiscount)})` : '')
        : `Giảm trực tiếp ${formatVNCurrency(v.discountValue || 0)}`;

    const minOrder = Number(v.minOrder ?? v.minOrderAmount ?? 0);
    const maxOrder = Number(v.maxOrder ?? v.maxOrderAmount ?? 0);
    let orderRangeText = 'Áp dụng cho mọi giá trị đơn hàng';
    if (minOrder > 0 && maxOrder > 0) {
        orderRangeText = `Từ ${formatVNCurrency(minOrder)} đến ${formatVNCurrency(maxOrder)}`;
    } else if (minOrder > 0) {
        orderRangeText = `Đơn tối thiểu ${formatVNCurrency(minOrder)}`;
    } else if (maxOrder > 0) {
        orderRangeText = `Đơn tối đa ${formatVNCurrency(maxOrder)}`;
    }

    const sDate = formatVoucherDateVN(v.startDate);
    const eDate = formatVoucherDateVN(v.endDate);
    let validityText = 'Đang có hiệu lực';
    if (sDate && eDate) validityText = `${sDate} – ${eDate}`;
    else if (eDate) validityText = `Đến hết ${eDate}`;
    else if (sDate) validityText = `Từ ${sDate}`;

    const uLimit = Number(v.usageLimit || 0);
    const uUsed = Number(v.usedCount || 0);
    const usageText = uLimit > 0
        ? `Còn ${Math.max(0, uLimit - uUsed)} / ${uLimit} lượt`
        : 'Không giới hạn lượt dùng';

    const actualSave = Number(v.actualDiscount || 0);
    const saveRowHtml = isShip && (checkoutState.subtotal || 0) >= 250000
        ? `<div class="vd-spec-row"><span class="vd-spec-lbl">Giảm trên đơn này:</span><span class="vd-spec-val" style="color:#0284c7;">Đơn đã Freeship (> 250.000đ)</span></div>`
        : `<div class="vd-spec-row"><span class="vd-spec-lbl">Ưu đãi ước tính:</span><span class="vd-spec-val" style="color:#16a34a;">-${formatVNCurrency(actualSave)}</span></div>`;

    document.getElementById('vdSpecs').innerHTML = `
        <div class="vd-spec-row"><span class="vd-spec-lbl">Mức giảm:</span><span class="vd-spec-val">${escapeHtml(discountText)}</span></div>
        ${saveRowHtml}
        <div class="vd-spec-row"><span class="vd-spec-lbl">Điều kiện đơn hàng:</span><span class="vd-spec-val">${escapeHtml(orderRangeText)}</span></div>
        <div class="vd-spec-row"><span class="vd-spec-lbl">Thời gian áp dụng:</span><span class="vd-spec-val">${escapeHtml(validityText)}</span></div>
        <div class="vd-spec-row"><span class="vd-spec-lbl">Số lượt còn lại:</span><span class="vd-spec-val">${escapeHtml(usageText)}</span></div>
    `;

    const statusBox = document.getElementById('vdStatusBox');
    if (v.tooLow) {
        statusBox.className = 'vd-status-box warn';
        statusBox.innerHTML = `<i class="fas fa-circle-exclamation"></i> <span>Đơn hàng hiện tại còn thiếu <strong>${formatVNCurrency(v.missingAmount)}</strong> để đạt mức tối thiểu ${formatVNCurrency(minOrder)}.</span>`;
    } else if (v.tooHigh) {
        statusBox.className = 'vd-status-box warn';
        statusBox.innerHTML = `<i class="fas fa-circle-exclamation"></i> <span>Đơn hàng hiện tại vượt quá mức tối đa ${formatVNCurrency(maxOrder)} của mã này.</span>`;
    } else {
        statusBox.className = 'vd-status-box ok';
        statusBox.innerHTML = `<i class="fas fa-circle-check"></i> <span>Đơn hàng hiện tại (${formatVNCurrency(checkoutState.subtotal || 0)}) đủ điều kiện áp dụng mã này.</span>`;
    }

    const actionBtn = document.getElementById('vdActionBtn');
    if (isApplied) {
        actionBtn.disabled = false;
        actionBtn.className = 'vd-btn-action remove';
        actionBtn.innerHTML = '<i class="fas fa-xmark"></i> Gỡ mã đang dùng';
        actionBtn.onclick = async function() {
            closeVoucherDetailModal();
            await removeSingleVoucher(catKey);
        };
    } else if (v.eligible !== false) {
        actionBtn.disabled = false;
        actionBtn.className = 'vd-btn-action ' + (isShip ? 'ship' : 'prod');
        actionBtn.innerHTML = '<i class="fas fa-check"></i> Áp dụng mã này';
        actionBtn.onclick = async function() {
            closeVoucherDetailModal();
            await applySingleVoucher(catKey, v.code);
        };
    } else {
        actionBtn.disabled = true;
        actionBtn.className = 'vd-btn-action';
        actionBtn.innerHTML = v.tooHigh ? 'Vượt giá trị tối đa' : 'Chưa đủ điều kiện';
        actionBtn.onclick = null;
    }

    document.getElementById('checkoutVoucherDetailModal').style.display = 'flex';
}

function closeVoucherDetailModal() {
    const el = document.getElementById('checkoutVoucherDetailModal');
    if (el) el.style.display = 'none';
}

window.openVoucherDetailModal = openVoucherDetailModal;
window.closeVoucherDetailModal = closeVoucherDetailModal;

/**
 * BƯỚC 4A: Áp dụng mã từ ô nhập bàn phím duy nhất dùng chung cho cả 2 loại mã
 * Tự động phân loại xem mã thuộc nhóm Vận chuyển hay Sản phẩm
 */
async function applyUnifiedVoucher() {
    const input = document.getElementById('unifiedVoucherInput') || document.getElementById('voucherInput');
    const btn = document.getElementById('btnApplyUnifiedVoucher');
    if (!input) return;

    const code = input.value.trim().toUpperCase();
    if (!code) {
        showVoucherError('Vui lòng nhập mã giảm giá!');
        return;
    }

    if (!checkoutState.cartItems || checkoutState.cartItems.length === 0) {
        showVoucherError('Đơn hàng chưa có sản phẩm nào!');
        return;
    }

    if (btn) btn.disabled = true;

    // Tự động nhận diện loại voucher
    let isShip = isShippingVoucher({ code: code });
    if (!isShip && checkoutState.allVouchers && checkoutState.allVouchers.length > 0) {
        const found = checkoutState.allVouchers.find(v => (v.code || '').toUpperCase() === code);
        if (found) {
            isShip = isShippingVoucher(found);
        }
    }

    const category = isShip ? 'SHIPPING' : 'PRODUCT';

    try {
        await applySingleVoucher(category, code);
        input.value = '';
    } finally {
        if (btn) btn.disabled = false;
    }
}

/**
 * BƯỚC 4B: Áp dụng một mã giảm giá (Theo loại: PRODUCT hoặc SHIPPING)
 * Cho phép áp dụng tối đa 1 mã sản phẩm VÀ 1 mã vận chuyển cho cùng 1 đơn hàng
 */
async function applySingleVoucher(type, specificCode) {
    const isShip = (type === 'SHIPPING');
    const inputId = isShip ? 'shippingVoucherInput' : 'productVoucherInput';
    const btnId = isShip ? 'btnApplyShippingVoucher' : 'btnApplyProductVoucher';
    const input = document.getElementById(inputId);
    const btn = document.getElementById(btnId);

    let code = (specificCode || (input ? input.value : '')).trim().toUpperCase();
    if (!code) {
        showVoucherError(isShip ? 'Vui lòng nhập mã giảm phí vận chuyển!' : 'Vui lòng nhập mã giảm giá sản phẩm!');
        return;
    }

    if (!checkoutState.cartItems || checkoutState.cartItems.length === 0) {
        showVoucherError('Đơn hàng chưa có sản phẩm nào!');
        return;
    }

    if (btn) btn.disabled = true;
    hideVoucherError();

    // Chuẩn bị 2 slot mã giảm giá
    const targetProductCode = isShip ? (checkoutState.appliedProductVoucher ? checkoutState.appliedProductVoucher.code : '') : code;
    const targetShippingCode = isShip ? code : (checkoutState.appliedShippingVoucher ? checkoutState.appliedShippingVoucher.code : '');

    try {
        const payload = {
            productCode: targetProductCode,
            shippingCode: targetShippingCode,
            code: code,
            items: checkoutState.cartItems.map(it => ({ bookId: it.id, quantity: it.quantity }))
        };

        const res = await fetch('/api/checkout/validate-voucher', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(payload)
        });

        const data = await res.json();
        if (data && data.success) {
            if (isShip) {
                checkoutState.appliedShippingVoucher = data.shippingVoucher || { code: code, title: 'Miễn/giảm phí vận chuyển' };
                checkoutState.shippingDiscountAmount = data.shippingDiscount !== undefined ? data.shippingDiscount : (data.discountAmount || 0);
            } else {
                checkoutState.appliedProductVoucher = data.productVoucher || { code: code, title: data.title || 'Giảm giá sản phẩm' };
                checkoutState.productDiscountAmount = data.productDiscount !== undefined ? data.productDiscount : (data.discountAmount || 0);
            }

            // Đồng bộ trạng thái chung
            checkoutState.discountAmount = data.totalDiscount !== undefined ? data.totalDiscount : (checkoutState.productDiscountAmount + checkoutState.shippingDiscountAmount);
            checkoutState.appliedVoucher = checkoutState.appliedProductVoucher || checkoutState.appliedShippingVoucher;

            if (input) input.value = '';
            const unifiedInput = document.getElementById('unifiedVoucherInput');
            if (unifiedInput) unifiedInput.value = '';

            updateAppliedVoucherBanners();
            calculateTotals();
            showToast(`Áp dụng mã ${code} thành công!`);
        } else {
            let errMsg = data && data.message ? data.message : `Mã giảm giá '${code}' không hợp lệ hoặc đã hết hạn. Vui lòng kiểm tra lại mã giảm giá!`;
            if (!errMsg.includes('kiểm tra lại mã giảm giá')) {
                errMsg += ' Vui lòng kiểm tra lại mã giảm giá!';
            }
            showVoucherError(errMsg);
            showToast(`⚠️ ${errMsg}`);
        }
    } catch (e) {
        console.error('Lỗi kiểm tra voucher:', e);
        showVoucherError('Không thể kết nối máy chủ để kiểm tra mã giảm giá!');
    } finally {
        if (btn) btn.disabled = false;
    }
}

/**
 * Hủy bỏ mã voucher đã áp dụng cho từng loại
 */
async function removeSingleVoucher(type) {
    const isShip = (type === 'SHIPPING');
    if (isShip) {
        checkoutState.appliedShippingVoucher = null;
        checkoutState.shippingDiscountAmount = 0;
    } else {
        checkoutState.appliedProductVoucher = null;
        checkoutState.productDiscountAmount = 0;
    }

    const remainingProduct = checkoutState.appliedProductVoucher ? checkoutState.appliedProductVoucher.code : '';
    const remainingShip = checkoutState.appliedShippingVoucher ? checkoutState.appliedShippingVoucher.code : '';

    if (remainingProduct || remainingShip) {
        try {
            const res = await fetch('/api/checkout/validate-voucher', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    productCode: remainingProduct,
                    shippingCode: remainingShip,
                    code: remainingProduct || remainingShip,
                    items: checkoutState.cartItems.map(it => ({ bookId: it.id, quantity: it.quantity }))
                })
            });
            const data = await res.json();
            if (data && data.success) {
                checkoutState.productDiscountAmount = data.productDiscount || 0;
                checkoutState.shippingDiscountAmount = data.shippingDiscount || 0;
                checkoutState.discountAmount = data.totalDiscount || 0;
            }
        } catch (e) {}
    } else {
        checkoutState.discountAmount = 0;
        checkoutState.appliedVoucher = null;
    }

    updateAppliedVoucherBanners();
    hideVoucherError();
    calculateTotals();
    showToast(isShip ? 'Đã bỏ áp dụng mã vận chuyển.' : 'Đã bỏ áp dụng mã giảm giá sản phẩm.');
}

/**
 * Cập nhật giao diện các banner mã giảm giá đã áp dụng
 */
function updateAppliedVoucherBanners() {
    // Banner sản phẩm
    const prodBanner = document.getElementById('appliedProductBanner');
    const prodCodeEl = document.getElementById('appliedProductCode');
    const prodTitleEl = document.getElementById('appliedProductTitle');
    const prodStatusEl = document.getElementById('productVoucherStatus');

    if (checkoutState.appliedProductVoucher) {
        if (prodBanner) prodBanner.style.display = 'flex';
        if (prodCodeEl) prodCodeEl.textContent = checkoutState.appliedProductVoucher.code;
        if (prodTitleEl) prodTitleEl.textContent = 'Đã giảm ' + formatVNCurrency(checkoutState.productDiscountAmount);
        if (prodStatusEl) {
            prodStatusEl.innerHTML = `<span style="color: #10b981; font-weight: 700;"><i class="fas fa-check-circle"></i> Đã áp dụng: ${checkoutState.appliedProductVoucher.code}</span>`;
        }
    } else {
        if (prodBanner) prodBanner.style.display = 'none';
        if (prodStatusEl) prodStatusEl.textContent = 'Chưa chọn mã';
    }

    // Banner vận chuyển
    const shipBanner = document.getElementById('appliedShippingBanner');
    const shipCodeEl = document.getElementById('appliedShippingCode');
    const shipTitleEl = document.getElementById('appliedShippingTitle');
    const shipStatusEl = document.getElementById('shippingVoucherStatus');

    if (checkoutState.appliedShippingVoucher) {
        if (shipBanner) shipBanner.style.display = 'flex';
        if (shipCodeEl) shipCodeEl.textContent = checkoutState.appliedShippingVoucher.code;
        if (shipTitleEl) {
            const baseShip = (checkoutState.subtotal || 0) >= 250000 ? 0 : 30000;
            shipTitleEl.textContent = (baseShip === 0 && (checkoutState.shippingDiscountAmount || 0) === 0)
                ? 'Đơn đã Freeship (> 250.000đ)'
                : ('Đã giảm ' + formatVNCurrency(checkoutState.shippingDiscountAmount) + ' phí ship');
        }
        if (shipStatusEl) {
            shipStatusEl.innerHTML = `<span style="color: #0284c7; font-weight: 700;"><i class="fas fa-check-circle"></i> Đã áp dụng: ${checkoutState.appliedShippingVoucher.code}</span>`;
        }
    } else {
        if (shipBanner) shipBanner.style.display = 'none';
        if (shipStatusEl) shipStatusEl.textContent = 'Chưa chọn mã';
    }
}

/**
 * Hàm tương thích ngược nếu có code cũ gọi applyVoucherCode / quickFillVoucher
 */
function applyVoucherCode() {
    applyUnifiedVoucher();
}

function removeVoucherCode() {
    removeSingleVoucher('PRODUCT');
    removeSingleVoucher('SHIPPING');
}

function quickFillVoucher(code) {
    const unifiedInput = document.getElementById('unifiedVoucherInput');
    if (unifiedInput) {
        unifiedInput.value = code;
        applyUnifiedVoucher();
    } else {
        const isShip = isShippingVoucher({ code: code });
        applySingleVoucher(isShip ? 'SHIPPING' : 'PRODUCT', code);
    }
}

function showVoucherError(msg) {
    const errBox = document.getElementById('voucherErrorMsg');
    if (errBox) {
        errBox.textContent = msg;
        errBox.style.display = 'block';
    }
}

function hideVoucherError() {
    const errBox = document.getElementById('voucherErrorMsg');
    if (errBox) {
        errBox.style.display = 'none';
    }
}

/**
 * BƯỚC 5 & 6: XỬ LÝ ĐẶT HÀNG CHÍNH (HANDLE PLACE ORDER)
 * Bắt buộc kiểm tra: Đăng nhập, Tồn kho, Địa chỉ thuộc tài khoản, Chống click nhiều lần
 */
async function handlePlaceOrder() {
    if (checkoutState.isSubmitting) return;

    hideCheckoutAlert();

    // 1. Kiểm tra giỏ hàng
    if (!checkoutState.cartItems || checkoutState.cartItems.length === 0) {
        showCheckoutAlert('Giỏ hàng trống! Vui lòng chọn ít nhất một cuốn sách.', 'warning');
        return;
    }

    // 2. Kiểm tra thông tin nhận hàng
    if (!checkoutState.selectedAddressId) {
        showCheckoutAlert('Thông tin nhận hàng chưa đầy đủ. Vui lòng chọn hoặc nhập lại thông tin nhận hàng!', 'danger');
        openAddAddressModal();
        return;
    }

    const selectedAddr = checkoutState.addresses ? checkoutState.addresses.find(a => a.id == checkoutState.selectedAddressId) : null;
    if (!selectedAddr) {
        showCheckoutAlert('Thông tin nhận hàng không hợp lệ hoặc chưa đầy đủ. Vui lòng nhập lại thông tin nhận hàng!', 'danger');
        openAddAddressModal();
        return;
    }

    const cleanPhone = (selectedAddr.phone || '').replace(/[\s.-]/g, '');
    if (!selectedAddr.recipientName || !selectedAddr.recipientName.trim() ||
        !cleanPhone || !/^[0-9]{9,11}$/.test(cleanPhone) ||
        !selectedAddr.addressDetail || !selectedAddr.addressDetail.trim() ||
        !selectedAddr.province || !selectedAddr.province.trim()) {
        showCheckoutAlert('Thông tin nhận hàng không hợp lệ hoặc chưa đầy đủ. Vui lòng nhập lại thông tin nhận hàng!', 'danger');
        openAddAddressModal();
        return;
    }

    const noteEl = document.getElementById('orderNoteInput');
    const note = noteEl ? noteEl.value.trim() : '';

    // Khóa nút để chống double-click (Chống tạo đơn trùng)
    const btnPlace = document.getElementById('btnPlaceOrder');
    setButtonLoading(btnPlace, true);
    checkoutState.isSubmitting = true;

    // Sinh request ID duy nhất
    const clientRequestId = 'req_' + Date.now() + '_' + Math.random().toString(36).substring(2, 8);

    const prodCode = checkoutState.appliedProductVoucher ? checkoutState.appliedProductVoucher.code : '';
    const shipCode = checkoutState.appliedShippingVoucher ? checkoutState.appliedShippingVoucher.code : '';
    const combinedVoucher = [prodCode, shipCode].filter(Boolean).join(', ');

    const orderPayload = {
        clientRequestId: clientRequestId,
        addressId: checkoutState.selectedAddressId,
        paymentMethod: checkoutState.paymentMethod,
        productVoucherCode: prodCode,
        shippingVoucherCode: shipCode,
        voucherCode: combinedVoucher,
        note: note,
        isBuyNow: !!checkoutState.isBuyNow,
        items: checkoutState.cartItems.map(it => ({ bookId: it.id, quantity: it.quantity }))
    };

    try {
        const res = await fetch('/api/checkout/place-order', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(orderPayload)
        });

        const data = await res.json();

        // 1. Kiểm tra chưa đăng nhập
        if (res.status === 401 || (data && data.needLogin)) {
            showToast('Vui lòng đăng nhập để hoàn tất đặt hàng!');
            setTimeout(() => {
                window.location.href = '/login?redirect=/checkout&require_login=true';
            }, 1000);
            return;
        }

        // 2. Kiểm tra không đủ tồn kho (KHO)
        if (data && data.stockError) {
            showCheckoutAlert(`⚠️ ${data.message}`, 'danger');
            showStockWarningModal(data.message);
            setButtonLoading(btnPlace, false);
            checkoutState.isSubmitting = false;
            return;
        }

        // 3. Nếu là phương thức THANH TOÁN TRỰC TUYẾN (ONLINE) -> Mở modal cổng thanh toán mô phỏng
        if (data && data.needsOnlineModal) {
            setButtonLoading(btnPlace, false);
            checkoutState.isSubmitting = false;
            openOnlinePaymentModal(data);
            return;
        }

        // 4. Nếu là phương thức COD thành công
        if (data && data.success) {
            if (checkoutState.isBuyNow) {
                // Đơn hàng Mua Ngay: Chỉ xóa phiên mua ngay, BẢO TOÀN toàn bộ giỏ hàng của người dùng!
                sessionStorage.removeItem('bookstore_buy_now');
            } else {
                // Xóa giỏ hàng trên trình duyệt theo tài khoản
                const cartKey = typeof getCartStorageKey === 'function' ? getCartStorageKey() : 'bookstore_cart';
                const noteKey = typeof getOrderNoteStorageKey === 'function' ? getOrderNoteStorageKey() : 'bookstore_order_note';
                localStorage.setItem(cartKey, '[]');
                localStorage.removeItem(noteKey);
                try {
                    fetch('/api/cart', {
                        method: 'POST',
                        headers: { 'Content-Type': 'application/json' },
                        credentials: 'include',
                        body: JSON.stringify([])
                    }).catch(() => {});
                } catch (e) {}

                if (typeof updateCartUI === 'function') updateCartUI();
            }

            showToast('🎉 Đặt hàng thành công! Đang chuyển hướng...');
            setTimeout(() => {
                window.location.href = data.redirectUrl || `/order-success?code=${encodeURIComponent(data.orderCode)}`;
            }, 800);
            return;
        }

        // Trường hợp lỗi khác từ server (Địa chỉ không hợp lệ, voucher hết hạn...)
        showCheckoutAlert(`❌ ${data.message || 'Đặt hàng thất bại. Vui lòng thử lại!'}`, 'danger');

    } catch (e) {
        console.error('Lỗi khi gửi yêu cầu đặt hàng:', e);
        showCheckoutAlert('Lỗi mạng hoặc máy chủ không phản hồi. Vui lòng kiểm tra lại kết nối!', 'danger');
    } finally {
        if (!checkoutState.paymentMethod || checkoutState.paymentMethod === 'COD') {
            setButtonLoading(btnPlace, false);
            checkoutState.isSubmitting = false;
        }
    }
}

/**
 * Mở modal thanh toán trực tuyến mô phỏng (VietQR / MoMo / Thẻ ATM)
 */
function openOnlinePaymentModal(data) {
    const modal = document.getElementById('onlinePaymentModal');
    const backdrop = document.getElementById('onlineModalBackdrop');
    if (!modal) return;

    const amount = data.totalAmount || checkoutState.grandTotal;
    const memo = 'BK' + Date.now().toString().slice(-6);

    document.getElementById('onlineModalAmount').textContent = formatVNCurrency(amount);
    document.getElementById('onlineTransferMemo').textContent = memo;

    // Sinh mã VietQR động theo thông tin MB Bank và số tiền của đơn hàng
    const qrUrl = `https://img.vietqr.io/image/MB-0355800532-compact2.png?amount=${Math.round(amount)}&addInfo=${encodeURIComponent(memo)}&accountName=${encodeURIComponent('Nguyen Thi Oanh')}`;
    const qrImg = document.getElementById('onlineQrImage');
    if (qrImg) qrImg.src = qrUrl;

    modal.style.display = 'block';
    if (backdrop) backdrop.style.display = 'block';

    // Đếm ngược 15 phút
    startOnlineCountdown(15 * 60);
}

function closeOnlinePaymentModal() {
    const modal = document.getElementById('onlinePaymentModal');
    const backdrop = document.getElementById('onlineModalBackdrop');
    if (modal) modal.style.display = 'none';
    if (backdrop) backdrop.style.display = 'none';
    if (checkoutState.onlineTimerInterval) clearInterval(checkoutState.onlineTimerInterval);
}

function startOnlineCountdown(seconds) {
    if (checkoutState.onlineTimerInterval) clearInterval(checkoutState.onlineTimerInterval);
    let remaining = seconds;
    const timerEl = document.getElementById('onlineCountdownTimer');

    function updateDisplay() {
        const m = Math.floor(remaining / 60);
        const s = remaining % 60;
        if (timerEl) timerEl.textContent = `${m.toString().padStart(2, '0')}:${s.toString().padStart(2, '0')}`;
        if (remaining <= 0) {
            clearInterval(checkoutState.onlineTimerInterval);
            simulatePaymentResult('FAILED');
        }
        remaining--;
    }

    updateDisplay();
    checkoutState.onlineTimerInterval = setInterval(updateDisplay, 1000);
}

/**
 * BƯỚC 6 & MỤC 3, 4: Mô phỏng kết quả thanh toán trực tuyến
 * - SUCCESS: Trừ kho, tạo đơn, trạng thái PAID, xóa giỏ hàng
 * - FAILED: KHÔNG TRỪ KHO, thông báo "Thanh toán thất bại", cho phép thanh toán lại hoặc chọn COD
 */
async function simulatePaymentResult(action) {
    const btnSuccess = document.getElementById('btnSimSuccess');
    const btnFail = document.getElementById('btnSimFailure');
    if (btnSuccess) btnSuccess.disabled = true;
    if (btnFail) btnFail.disabled = true;

    const prodCode = checkoutState.appliedProductVoucher ? checkoutState.appliedProductVoucher.code : '';
    const shipCode = checkoutState.appliedShippingVoucher ? checkoutState.appliedShippingVoucher.code : '';
    const combinedVoucher = [prodCode, shipCode].filter(Boolean).join(', ');

    const payload = {
        action: action, // 'SUCCESS' hoặc 'FAILED'
        addressId: checkoutState.selectedAddressId,
        productVoucherCode: prodCode,
        shippingVoucherCode: shipCode,
        voucherCode: combinedVoucher,
        note: document.getElementById('orderNoteInput') ? document.getElementById('orderNoteInput').value.trim() : '',
        isBuyNow: !!checkoutState.isBuyNow,
        items: checkoutState.cartItems.map(it => ({ bookId: it.id, quantity: it.quantity }))
    };

    try {
        const res = await fetch('/api/payment/confirm-online', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(payload)
        });

        const data = await res.json();
        closeOnlinePaymentModal();

        // 1. Trường hợp THANH TOÁN THẤT BẠI
        if (action === 'FAILED' || (data && data.paymentFailed)) {
            showCheckoutAlert(
                `<strong><i class="fas fa-triangle-exclamation"></i> Thanh toán thất bại!</strong> Giao dịch thanh toán trực tuyến không thành công hoặc do bạn hủy bỏ. Kho hàng chưa bị trừ. Bạn có thể bấm nút <strong>Thử thanh toán lại</strong> hoặc chuyển sang <strong>Thanh toán khi nhận hàng (COD)</strong>.`,
                'danger',
                true // Có nút chuyển sang COD
            );
            return;
        }

        // 2. Trường hợp KHÔNG ĐỦ TỒN KHO khi xác nhận
        if (data && data.stockError) {
            showCheckoutAlert(`⚠️ ${data.message}`, 'danger');
            showStockWarningModal(data.message);
            return;
        }

        // 3. Trường hợp THANH TOÁN THÀNH CÔNG
        if (data && data.success) {
            if (checkoutState.isBuyNow) {
                // Đơn hàng Mua Ngay: Chỉ xóa phiên mua ngay, BẢO TOÀN toàn bộ giỏ hàng của người dùng!
                sessionStorage.removeItem('bookstore_buy_now');
            } else {
                const cartKey = typeof getCartStorageKey === 'function' ? getCartStorageKey() : 'bookstore_cart';
                const noteKey = typeof getOrderNoteStorageKey === 'function' ? getOrderNoteStorageKey() : 'bookstore_order_note';
                localStorage.setItem(cartKey, '[]');
                localStorage.removeItem(noteKey);
                try {
                    fetch('/api/cart', {
                        method: 'POST',
                        headers: { 'Content-Type': 'application/json' },
                        credentials: 'include',
                        body: JSON.stringify([])
                    }).catch(() => {});
                } catch (e) {}

                if (typeof updateCartUI === 'function') updateCartUI();
            }

            showToast('🎉 Thanh toán trực tuyến thành công! Đang chuyển hướng...');
            setTimeout(() => {
                window.location.href = data.redirectUrl || `/order-success?code=${encodeURIComponent(data.orderCode)}`;
            }, 800);
            return;
        }

        showCheckoutAlert(`❌ ${data.message || 'Giao dịch gặp lỗi.'}`, 'danger');

    } catch (e) {
        console.error('Lỗi xác nhận thanh toán trực tuyến:', e);
        showCheckoutAlert('Lỗi mạng khi kết nối tới cổng thanh toán!', 'danger');
    } finally {
        if (btnSuccess) btnSuccess.disabled = false;
        if (btnFail) btnFail.disabled = false;
    }
}

/**
 * Hiển thị cảnh báo lỗi trên giao diện Đặt hàng
 */
function showCheckoutAlert(msg, type = 'danger', showSwitchToCod = false) {
    const banner = document.getElementById('checkoutAlertBanner');
    if (!banner) return;

    let switchBtnHtml = '';
    if (showSwitchToCod) {
        switchBtnHtml = `
            <div style="margin-top: 10px; display: flex; gap: 10px;">
                <button type="button" class="btn-alert-switch-cod" onclick="switchToCodAndOrder()">
                    <i class="fas fa-hand-holding-dollar"></i> Chuyển sang thanh toán khi nhận hàng (COD)
                </button>
                <button type="button" class="btn-alert-retry-online" onclick="handlePlaceOrder()">
                    <i class="fas fa-rotate"></i> Thử thanh toán online lại
                </button>
            </div>
        `;
    }

    banner.className = `checkout-alert-box alert-${type}`;
    banner.innerHTML = `
        <div class="alert-content">
            <div class="alert-msg">${msg}</div>
            ${switchBtnHtml}
        </div>
        <button type="button" class="btn-close-alert" onclick="hideCheckoutAlert()">&times;</button>
    `;
    banner.style.display = 'flex';
    banner.scrollIntoView({ behavior: 'smooth', block: 'center' });
}

function hideCheckoutAlert() {
    const banner = document.getElementById('checkoutAlertBanner');
    if (banner) banner.style.display = 'none';
}

function switchToCodAndOrder() {
    onPaymentMethodChange('COD');
    hideCheckoutAlert();
    handlePlaceOrder();
}

/**
 * Modal thêm địa chỉ nhận hàng
 */
function openAddAddressModal() {
    const modal = document.getElementById('addAddressModal');
    const backdrop = document.getElementById('addAddressModalBackdrop');
    if (typeof hideAddressModalAlert === 'function') hideAddressModalAlert();
    if (typeof clearAddressInputErrors === 'function') clearAddressInputErrors();

    // Reset ID về rỗng (chế độ thêm mới)
    const editIdEl = document.getElementById('editAddressId');
    if (editIdEl) editIdEl.value = '';

    // Cập nhật tiêu đề modal và nút lưu
    const titleTextEl = document.getElementById('addressModalTitleText');
    if (titleTextEl) titleTextEl.textContent = 'Thêm Địa Chỉ Nhận Hàng Mới';
    const btnSaveText = document.getElementById('btnSaveAddressText');
    if (btnSaveText) btnSaveText.textContent = 'Lưu Địa Chỉ';

    // Xóa sạch giá trị form
    const nameInput = document.getElementById('newAddrName');
    const phoneInput = document.getElementById('newAddrPhone');
    const detailInput = document.getElementById('newAddrDetail');
    const isDefaultInput = document.getElementById('newAddrIsDefault');

    if (nameInput) nameInput.value = '';
    if (phoneInput) phoneInput.value = '';
    if (detailInput) detailInput.value = '';
    if (isDefaultInput) isDefaultInput.checked = (!checkoutState.addresses || checkoutState.addresses.length === 0);

    if (modal) {
        modal.style.display = 'block';
        initAddressDropdowns();
        // Tự động điền trước thông tin người dùng nếu các trường còn trống
        if (nameInput && !nameInput.value && checkoutState.user && checkoutState.user.fullName) {
            nameInput.value = checkoutState.user.fullName;
        }
        if (phoneInput && !phoneInput.value && checkoutState.user && checkoutState.user.phone) {
            phoneInput.value = checkoutState.user.phone;
        }
    }
    if (backdrop) backdrop.style.display = 'block';
}

/**
 * Modal chỉnh sửa địa chỉ nhận hàng hiện có
 */
function openEditAddressModal(addrId) {
    if (!checkoutState.addresses || checkoutState.addresses.length === 0) {
        showToast('Không có dữ liệu địa chỉ để sửa!');
        return;
    }

    const addr = checkoutState.addresses.find(a => a.id === addrId);
    if (!addr) {
        showToast('Không tìm thấy thông tin địa chỉ cần chỉnh sửa!');
        return;
    }

    const modal = document.getElementById('addAddressModal');
    const backdrop = document.getElementById('addAddressModalBackdrop');
    if (typeof hideAddressModalAlert === 'function') hideAddressModalAlert();
    if (typeof clearAddressInputErrors === 'function') clearAddressInputErrors();

    // Gán ID địa chỉ đang chỉnh sửa
    const editIdEl = document.getElementById('editAddressId');
    if (editIdEl) editIdEl.value = addr.id;

    // Cập nhật tiêu đề modal và nút lưu
    const titleTextEl = document.getElementById('addressModalTitleText');
    if (titleTextEl) titleTextEl.textContent = 'Chỉnh Sửa Địa Chỉ Nhận Hàng';
    const btnSaveText = document.getElementById('btnSaveAddressText');
    if (btnSaveText) btnSaveText.textContent = 'Cập Nhật Địa Chỉ';

    // Điền dữ liệu cơ bản
    const nameInput = document.getElementById('newAddrName');
    const phoneInput = document.getElementById('newAddrPhone');
    const detailInput = document.getElementById('newAddrDetail');
    const isDefaultInput = document.getElementById('newAddrIsDefault');

    if (nameInput) nameInput.value = addr.recipientName || '';
    if (phoneInput) phoneInput.value = addr.phone || '';
    if (detailInput) detailInput.value = addr.addressDetail || '';
    if (isDefaultInput) isDefaultInput.checked = !!addr.isDefault;

    // Khởi tạo danh sách Tỉnh/Thành phố
    initAddressDropdowns();

    const provSelect = document.getElementById('newAddrProvince');
    const distSelect = document.getElementById('newAddrDistrict');
    const wardSelect = document.getElementById('newAddrWard');

    if (provSelect && addr.province) {
        provSelect.value = addr.province;
        onProvinceChange(); // Đổ danh sách quận/huyện theo tỉnh

        if (distSelect && addr.district) {
            // Chuẩn hóa tên district cũ (nếu từng là "Thành phố trung tâm" thì đổi thành "TP. Bắc Giang")
            let targetDistrict = addr.district;
            if (addr.province === 'Bắc Giang' && targetDistrict === 'Thành phố trung tâm') {
                targetDistrict = 'TP. Bắc Giang';
            }
            distSelect.value = targetDistrict;

            // Nếu dropdown chưa có lựa chọn này, tự tạo thêm option để giữ dữ liệu
            if (!distSelect.value) {
                const opt = document.createElement('option');
                opt.value = targetDistrict;
                opt.textContent = targetDistrict;
                distSelect.appendChild(opt);
                distSelect.value = targetDistrict;
            }

            onDistrictChange(); // Đổ danh sách phường/xã theo quận/huyện

            if (wardSelect && addr.ward) {
                wardSelect.value = addr.ward;
                // Nếu dropdown chưa có phường/xã này, tự tạo option
                if (!wardSelect.value) {
                    const opt = document.createElement('option');
                    opt.value = addr.ward;
                    opt.textContent = addr.ward;
                    wardSelect.appendChild(opt);
                    wardSelect.value = addr.ward;
                }
            }
        }
    }

    if (modal) modal.style.display = 'block';
    if (backdrop) backdrop.style.display = 'block';
}

/* ==========================================================================
   DỮ LIỆU CÁC TỈNH/THÀNH PHỐ, QUẬN/HUYỆN, PHƯỜNG/XÃ CHUẨN XÁC VIỆT NAM
   ========================================================================== */
const VN_LOCATIONS = {
    "Bắc Giang": {
        "TP. Bắc Giang": ["Phường Dĩnh Kế", "Phường Hoàng Văn Thụ", "Phường Lê Lợi", "Phường Mỹ Độ", "Phường Ngô Quyền", "Phường Song Mai", "Phường Thọ Xương", "Phường Trần Nguyên Hãn", "Phường Trần Phú", "Phường Xương Giang", "Phường Đa Mai", "Xã Dĩnh Trì", "Xã Đồng Sơn", "Xã Song Khê", "Xã Tân Mỹ", "Xã Tân Tiến"],
        "Thị xã Việt Yên": ["Phường Bích Động", "Phường Nếnh", "Phường Tăng Tiến", "Phường Hồng Thái", "Phường Quảng Minh", "Phường Ninh Sơn", "Phường Vân Trung", "Phường Quang Châu", "Phường Tự Lạn", "Xã Hương Mai", "Xã Minh Đức", "Xã Nghĩa Trung", "Xã Tiên Sơn", "Xã Trung Sơn", "Xã Thượng Lan", "Xã Vân Hà", "Xã Việt Tiến"],
        "Huyện Hiệp Hòa": ["Thị trấn Thắng", "Thị trấn Bắc Lý", "Xã Châu Minh", "Xã Đoan Bái", "Xã Danh Thắng", "Xã Đông Lỗ", "Xã Đồng Tân", "Xã Hòa Sơn", "Xã Hợp Thịnh", "Xã Hùng Sơn", "Xã Hương Lâm", "Xã Lương Phong", "Xã Mai Đình", "Xã Mai Trung", "Xã Ngọc Sơn", "Xã Quang Minh", "Xã Thái Sơn", "Xã Thanh Vân", "Xã Thường Thắng", "Xã Xuân Cẩm"],
        "Huyện Lạng Giang": ["Thị trấn Vôi", "Thị trấn Kép", "Xã An Hà", "Xã Dương Đức", "Xã Đại Lâm", "Xã Đào Mỹ", "Xã Hương Lạc", "Xã Hương Sơn", "Xã Mỹ Hà", "Xã Mỹ Thái", "Xã Nghĩa Hòa", "Xã Nghĩa Hưng", "Xã Quang Thịnh", "Xã Tân Dĩnh", "Xã Tân Hưng", "Xã Tân Thanh", "Xã Thái Đào", "Xã Tiên Lục", "Xã Xuân Hương", "Xã Yên Mỹ"],
        "Huyện Lục Nam": ["Thị trấn Đồi Ngô", "Thị trấn Phương Sơn", "Xã Bảo Đài", "Xã Bảo Sơn", "Xã Bình Sơn", "Xã Cẩm Lý", "Xã Chu Điện", "Xã Cương Sơn", "Xã Đan Hội", "Xã Đông Hưng", "Xã Đông Phú", "Xã Huyền Sơn", "Xã Khám Lạng", "Xã Lan Mẫu", "Xã Lục Sơn", "Xã Nghĩa Phương", "Xã Tam Dị", "Xã Thanh Lâm", "Xã Tiên Nha", "Xã Trường Giang", "Xã Trường Sơn", "Xã Vô Tranh", "Xã Vũ Xá", "Xã Yên Sơn"],
        "Huyện Lục Ngạn": ["Thị trấn Chũ", "Xã Biển Động", "Xã Biên Sơn", "Xã Cấm Sơn", "Xã Đèo Gia", "Xã Đồng Cốc", "Xã Giáp Sơn", "Xã Hộ Đáp", "Xã Hồng Giang", "Xã Kiên Lao", "Xã Kiên Thành", "Xã Kim Sơn", "Xã Mỹ An", "Xã Nam Dương", "Xã Phì Điền", "Xã Phong Minh", "Xã Phong Vân", "Xã Phú Nhuận", "Xã Quý Sơn", "Xã Sa Lý", "Xã Sơn Hải", "Xã Tân Hoa", "Xã Tân Lập", "Xã Tân Mộc", "Xã Tân Quang", "Xã Tân Sơn", "Xã Thanh Hải", "Xã Trù Hựu"],
        "Huyện Tân Yên": ["Thị trấn Cao Thượng", "Thị trấn Nhã Nam", "Xã An Dương", "Xã Cao Xá", "Xã Đại Hóa", "Xã Hợp Đức", "Xã Lam Cốt", "Xã Lan Giới", "Xã Liên Chung", "Xã Liên Sơn", "Xã Ngọc Châu", "Xã Ngọc Lý", "Xã Ngọc Thiện", "Xã Ngọc Vân", "Xã Phúc Hòa", "Xã Phúc Sơn", "Xã Quang Tiến", "Xã Quế Nham", "Xã Song Vân", "Xã Tân Trung", "Xã Việt Lập", "Xã Việt Ngọc"],
        "Huyện Yên Dũng": ["Thị trấn Nham Biền", "Thị trấn Tân An", "Xã Cảnh Thụy", "Xã Đồng Phúc", "Xã Đồng Việt", "Xã Đức Giang", "Xã Hương Gián", "Xã Lãng Ngâm", "Xã Lão Hộ", "Xã Nội Hoàng", "Xã Quỳnh Sơn", "Xã Tiền Phong", "Xã Trí Yên", "Xã Tư Mại", "Xã Xuân Phú", "Xã Yên Lư"],
        "Huyện Yên Thế": ["Thị trấn Phồn Xương", "Thị trấn Bố Hạ", "Xã An Thượng", "Xã Canh Nậu", "Xã Đồng Hưu", "Xã Đồng Kỳ", "Xã Đồng Lạc", "Xã Đồng Tâm", "Xã Đồng Tiến", "Xã Đồng Vương", "Xã Hương Vĩ", "Xã Tam Hiệp", "Xã Tam Tiến", "Xã Tân Hiệp", "Xã Tân Sỏi", "Xã Tiến Thắng", "Xã Xuân Lương"],
        "Huyện Sơn Động": ["Thị trấn An Châu", "Thị trấn Tây Yên Tử", "Xã An Bá", "Xã An Lạc", "Xã Cẩm Đàn", "Xã Dương Hưu", "Xã Giáo Liêm", "Xã Hữu Sản", "Xã Lệ Viễn", "Xã Long Sơn", "Xã Phúc Sơn", "Xã Tuấn Đạo", "Xã Vân Sơn", "Xã Vĩnh An", "Xã Yên Định"]
    },
    "Bắc Ninh": {
        "TP. Bắc Ninh": ["Phường Đại Phúc", "Phường Đáp Cầu", "Phường Hạp Lĩnh", "Phường Khắc Niệm", "Phường Khúc Xuyên", "Phường Kinh Bắc", "Phường Ninh Xá", "Phường Suối Hoa", "Phường Thị Cầu", "Phường Tiền An", "Phường Vạn An", "Phường Vân Dương", "Phường Vệ An", "Phường Võ Cường", "Phường Vũ Ninh"],
        "TP. Từ Sơn": ["Phường Châu Khê", "Phường Đình Bảng", "Phường Đồng Kỵ", "Phường Đông Ngàn", "Phường Đồng Nguyên", "Phường Hương Mạc", "Phường Phù Chẩn", "Phường Phù Khê", "Phường Tân Hồng", "Phường Trang Hạ"],
        "Thị xã Thuận Thành": ["Phường Hồ", "Phường An Bình", "Phường Gia Đông", "Phường Hà Mãn", "Phường Ninh Xá", "Phường Song Hồ", "Phường Thanh Khương", "Phường Trạm Lộ", "Phường Trí Quả", "Phường Xuân Lâm"],
        "Thị xã Quế Võ": ["Phường Phố Mới", "Phường Bằng An", "Phường Bồng Lai", "Phường Cách Bi", "Phường Đại Xuân", "Phường Nhân Hòa", "Phường Phương Liễu", "Phường Phượng Mao", "Phường Quế Tân", "Phường Việt Hùng"],
        "Huyện Yên Phong": ["Thị trấn Chờ", "Xã Dũng Liệt", "Xã Đông Phong", "Xã Đông Thọ", "Xã Đông Tiến", "Xã Hòa Tiến", "Xã Long Châu", "Xã Tam Đa", "Xã Tam Giang", "Xã Thụy Hòa", "Xã Trung Nghĩa", "Xã Văn Môn", "Xã Yên Phụ", "Xã Yên Trung"],
        "Huyện Tiên Du": ["Thị trấn Lim", "Xã Cảnh Hưng", "Xã Đại Đồng", "Xã Hoàn Sơn", "Xã Lạc Vệ", "Xã Liên Bão", "Xã Minh Đạo", "Xã Nội Duệ", "Xã Phật Tích", "Xã Phú Lâm", "Xã Tân Chi", "Xã Tri Phương", "Xã Việt Đoàn"],
        "Huyện Gia Bình": ["Thị trấn Gia Bình", "Xã Bình Dương", "Xã Cao Đức", "Xã Đại Bái", "Xã Đại Lai", "Xã Đông Cứu", "Xã Giang Sơn", "Xã Lãng Ngâm", "Xã Nhân Thắng", "Xã Quỳnh Phú", "Xã Song Giang", "Xã Thái Bảo", "Xã Vạn Ninh", "Xã Xuân Lai"],
        "Huyện Lương Tài": ["Thị trấn Thứa", "Xã An Thịnh", "Xã Bình Định", "Xã Lai Hạ", "Xã Lâm Thao", "Xã Minh Tân", "Xã Mỹ Hương", "Xã Phú Hòa", "Xã Phú Lương", "Xã Quảng Phú", "Xã Tân Lãng", "Xã Trung Chính", "Xã Trung Kênh", "Xã Trừng Xá"]
    },
    "Hà Nội": {
        "Cầu Giấy": ["Phường Dịch Vọng", "Phường Dịch Vọng Hậu", "Phường Mai Dịch", "Phường Nghĩa Đô", "Phường Nghĩa Tân", "Phường Quan Hoa", "Phường Trung Hòa", "Phường Yên Hòa"],
        "Ba Đình": ["Phường Cống Vị", "Phường Điện Biên", "Phường Đội Cấn", "Phường Giảng Võ", "Phường Kim Mã", "Phường Liễu Giai", "Phường Ngọc Hà", "Phường Phúc Xá", "Phường Trúc Bạch", "Phường Vĩnh Phúc"],
        "Đống Đa": ["Phường Cát Linh", "Phường Hàng Bột", "Phường Khâm Thiên", "Phường Kim Liên", "Phường Láng Hạ", "Phường Láng Thượng", "Phường Ô Chợ Dừa", "Phường Phương Liên", "Phường Quần Ngựa", "Phường Văn Miếu"],
        "Hai Bà Trưng": ["Phường Bách Khoa", "Phường Bạch Đằng", "Phường Bùi Thị Xuân", "Phường Đồng Nhân", "Phường Minh Khai", "Phường Phạm Đình Hổ", "Phường Phố Huế", "Phường Trương Định", "Phường Vĩnh Tuy"],
        "Hoàn Kiếm": ["Phường Cửa Đông", "Phường Cửa Nam", "Phường Đồng Xuân", "Phường Hàng Bạc", "Phường Hàng Bài", "Phường Hàng Bồ", "Phường Hàng Bông", "Phường Hàng Mã", "Phường Tràng Tiền"],
        "Thanh Xuân": ["Phường Hạ Đình", "Phường Khương Đình", "Phường Khương Mai", "Phường Khương Trung", "Phường Nhân Chính", "Phường Phương Liệt", "Phường Thanh Xuân Bắc", "Phường Thanh Xuân Nam", "Phường Thanh Xuân Trung"],
        "Nam Từ Liêm": ["Phường Cầu Diễn", "Phường Đại Mỗ", "Phường Mễ Trì", "Phường Mỹ Đình 1", "Phường Mỹ Đình 2", "Phường Phú Đô", "Phường Tây Mỗ", "Phường Trung Văn"],
        "Bắc Từ Liêm": ["Phường Cổ Nhuế 1", "Phường Cổ Nhuế 2", "Phường Đức Thắng", "Phường Đông Ngạc", "Phường Thụy Phương", "Phường Tây Tựu", "Phường Minh Khai", "Phường Phú Diễn"],
        "Hoàng Mai": ["Phường Định Công", "Phường Giáp Bát", "Phường Hoàng Liệt", "Phường Hoàng Văn Thụ", "Phường Linh Nam", "Phường Mai Động", "Phường Tân Mai", "Phường Thanh Trì", "Phường Yên Sở"],
        "Long Biên": ["Phường Bồ Đề", "Phường Đức Giang", "Phường Gia Thụy", "Phường Giang Biên", "Phường Long Biên", "Phường Ngọc Lâm", "Phường Ngọc Thụy", "Phường Phúc Đồng", "Phường Sài Đồng"],
        "Hà Đông": ["Phường Biên Giang", "Phường Dương Nội", "Phường Hà Cầu", "Phường Mộ Lao", "Phường Nguyễn Trãi", "Phường Phú La", "Phường Phúc La", "Phường Quang Trung", "Phường Vạn Phúc", "Phường Yên Nghĩa"],
        "Thanh Trì": ["Thị trấn Văn Điển", "Xã Đại Áng", "Xã Đông Mỹ", "Xã Duyên Hà", "Xã Ngũ Hiệp", "Xã Ngọc Hồi", "Xã Tả Thanh Oai", "Xã Tân Triều", "Xã Thanh Liệt", "Xã Vĩnh Quỳnh"],
        "Gia Lâm": ["Thị trấn Trâu Quỳ", "Thị trấn Yên Viên", "Xã Cổ Bi", "Xã Đặng Xá", "Xã Bát Tràng", "Xã Phù Đổng", "Xã Dương Xá"]
    },
    "TP. Hồ Chí Minh": {
        "Quận 1": ["Phường Bến Nghé", "Phường Bến Thành", "Phường Cầu Kho", "Phường Cầu Ông Lãnh", "Phường Cô Giang", "Phường Đa Kao", "Phường Nguyễn Cư Trinh", "Phường Nguyễn Thái Bình", "Phường Phạm Ngũ Lão", "Phường Tân Định"],
        "TP. Thủ Đức": ["Phường An Khánh", "Phường An Phú", "Phường Bình Thọ", "Phường Hiệp Phú", "Phường Linh Trung", "Phường Linh Xuân", "Phường Phước Long A", "Phường Phước Long B", "Phường Tăng Nhơn Phú A", "Phường Thảo Điền", "Phường Tam Bình"],
        "Quận 3": ["Phường 1", "Phường 2", "Phường 3", "Phường 4", "Phường 5", "Phường Võ Thị Sáu"],
        "Quận 5": ["Phường 1", "Phường 2", "Phường 3", "Phường 4", "Phường 5", "Phường 6", "Phường 7", "Phường 8", "Phường 9", "Phường 10", "Phường 11", "Phường 12"],
        "Quận 7": ["Phường Bình Thuận", "Phường Phú Mỹ", "Phường Phú Thuận", "Phường Tân Hưng", "Phường Tân Kiểng", "Phường Tân Phong", "Phường Tân Quy"],
        "Quận 10": ["Phường 1", "Phường 2", "Phường 4", "Phường 9", "Phường 12", "Phường 14", "Phường 15"],
        "Bình Thạnh": ["Phường 1", "Phường 2", "Phường 3", "Phường 11", "Phường 13", "Phường 15", "Phường 17", "Phường 19", "Phường 22", "Phường 25", "Phường 26"],
        "Tân Bình": ["Phường 1", "Phường 2", "Phường 4", "Phường 12", "Phường 13", "Phường 14", "Phường 15"],
        "Gò Vấp": ["Phường 1", "Phường 3", "Phường 5", "Phường 7", "Phường 10", "Phường 11", "Phường 12", "Phường 17"],
        "Phú Nhuận": ["Phường 1", "Phường 2", "Phường 3", "Phường 5", "Phường 7", "Phường 9", "Phường 11", "Phường 15"],
        "Bình Tân": ["Phường An Lạc", "Phường An Lạc A", "Phường Bình Hưng Hòa", "Phường Bình Trị Đông", "Phường Tân Tạo"],
        "Bình Chánh": ["Thị trấn Tân Túc", "Xã An Phú Tây", "Xã Bình Chánh", "Xã Bình Hưng", "Xã Phong Phú", "Xã Vĩnh Lộc A", "Xã Vĩnh Lộc B"]
    },
    "Đà Nẵng": {
        "Hải Châu": ["Phường Bình Hiên", "Phường Bình Thuận", "Phường Hải Châu I", "Phường Hải Châu II", "Phường Hòa Cường Bắc", "Phường Hòa Cường Nam", "Phường Phước Ninh", "Phường Thạch Thang"],
        "Thanh Khê": ["Phường An Khê", "Phường Chính Gián", "Phường Hòa Khê", "Phường Tam Thuận", "Phường Tân Chính", "Phường Thanh Khê Đông", "Phường Thanh Khê Tây", "Phường Vĩnh Trung"],
        "Sơn Trà": ["Phường An Hải Bắc", "Phường An Hải Đông", "Phường An Hải Tây", "Phường Mân Thái", "Phường Nại Hiên Đông", "Phường Phước Mỹ", "Phường Thọ Quang"],
        "Ngũ Hành Sơn": ["Phường Hòa Hải", "Phường Hòa Quý", "Phường Khuê Mỹ", "Phường Mỹ An"],
        "Liên Chiểu": ["Phường Hòa Hiệp Bắc", "Phường Hòa Hiệp Nam", "Phường Hòa Khánh Bắc", "Phường Hòa Khánh Nam", "Phường Hòa Minh"],
        "Cẩm Lệ": ["Phường Hòa An", "Phường Hòa Phát", "Phường Hòa Thọ Đông", "Phường Hòa Thọ Tây", "Phường Hòa Xuân", "Phường Khuê Trung"]
    },
    "Hải Phòng": {
        "Hồng Bàng": ["Phường Hoàng Văn Thụ", "Phường Minh Khai", "Phường Phan Bội Châu", "Phường Quán Toan", "Phường Thượng Lý"],
        "Ngô Quyền": ["Phường Cầu Đất", "Phường Đằng Giang", "Phường Đông Khê", "Phường Lạch Tray", "Phường Máy Tơ"],
        "Lê Chân": ["Phường An Biên", "Phường Cát Dài", "Phường Dư Hàng", "Phường Kênh Dương", "Phường Niệm Nghĩa"],
        "Hải An": ["Phường Cát Bi", "Phường Đằng Hải", "Phường Đằng Lâm", "Phường Đông Hải 1", "Phường Đông Hải 2", "Phường Nam Hải", "Phường Thành Tô", "Phường Tràng Cát"],
        "Kiến An": ["Phường Bắc Sơn", "Phường Đồng Hòa", "Phường Nam Sơn", "Phường Ngọc Sơn", "Phường Phù Liễn", "Phường Quán Trữ", "Phường Trần Thành Ngọ", "Phường Văn Đẩu"],
        "Thủy Nguyên": ["Thị trấn Núi Đèo", "Thị trấn Minh Đức", "Xã An Lư", "Xã Hoa Động", "Xã Hoàng Động", "Xã Kiền Bái", "Xã Lâm Động", "Xã Lập Lễ", "Xã Thủy Đường"]
    },
    "Cần Thơ": {
        "Ninh Kiều": ["Phường An Bình", "Phường An Cư", "Phường An Hòa", "Phường An Khánh", "Phường An Nghiệp", "Phường Cái Khế", "Phường Tân An", "Phường Thới Bình", "Phường Xuân Khánh"],
        "Bình Thủy": ["Phường An Thới", "Phường Bình Thủy", "Phường Bùi Hữu Nghĩa", "Phường Long Hòa", "Phường Long Tuyền", "Phường Trà Nóc"],
        "Cái Răng": ["Phường Ba Láng", "Phường Hưng Phú", "Phường Hưng Thạnh", "Phường Lê Bình", "Phường Phú Thứ", "Phường Tân Phú", "Phường Yên Châu"]
    },
    "Quảng Ninh": {
        "TP. Hạ Long": ["Phường Bạch Đằng", "Phường Bãi Cháy", "Phường Cao Thắng", "Phường Cao Xanh", "Phường Hà Khẩu", "Phường Hà Lầm", "Phường Hà Phong", "Phường Hà Trung", "Phường Hà Tu", "Phường Hoành Bồ", "Phường Hùng Thắng", "Phường Hồng Gai", "Phường Hồng Hà", "Phường Hồng Hải", "Phường Trần Hưng Đạo", "Phường Tuần Châu", "Phường Việt Hưng", "Phường Yết Kiêu"],
        "TP. Cẩm Phả": ["Phường Cẩm Bình", "Phường Cẩm Đông", "Phường Cẩm Phú", "Phường Cẩm Sơn", "Phường Cẩm Tây", "Phường Cẩm Thạch", "Phường Cẩm Thành", "Phường Cẩm Thịnh", "Phường Cẩm Trung", "Phường Cửa Ông", "Phường Mông Dương", "Phường Quang Hanh"],
        "TP. Uông Bí": ["Phường Bắc Sơn", "Phường Nam Khê", "Phường Phương Đông", "Phường Phương Nam", "Phường Quang Trung", "Phường Thanh Sơn", "Phường Trưng Vương", "Phường Vàng Danh", "Phường Yên Thanh"],
        "TP. Móng Cái": ["Phường Bình Ngọc", "Phường Hải Hòa", "Phường Hải Yên", "Phường Ka Long", "Phường Ninh Dương", "Phường Trà Cổ", "Phường Trần Phú"],
        "Thị xã Quảng Yên": ["Phường Cộng Hòa", "Phường Đông Mai", "Phường Hà An", "Phường Minh Thành", "Phường Nam Hòa", "Phường Phong Cốc", "Phường Phong Hải", "Phường Quảng Yên", "Phường Tân An", "Phường Yên Giang", "Phường Yên Hải"]
    },
    "Hải Dương": {
        "TP. Hải Dương": ["Phường Ái Quốc", "Phường Bình Hàn", "Phường Cẩm Thượng", "Phường Hải Tân", "Phường Lê Thanh Nghị", "Phường Nam Đồng", "Phường Ngọc Châu", "Phường Nguyễn Trãi", "Phường Nhị Châu", "Phường Quang Trung", "Phường Tân Bình", "Phường Tân Hưng", "Phường Thạch Khôi", "Phường Thanh Bình", "Phường Trần Hưng Đạo", "Phường Trần Phú", "Phường Tứ Minh", "Phường Việt Hòa"],
        "TP. Chí Linh": ["Phường An Lạc", "Phường Bến Tắm", "Phường Cổ Thành", "Phường Cộng Hòa", "Phường Đồng Lạc", "Phường Hoàng Tân", "Phường Hoàng Tiến", "Phường Phả Lại", "Phường Sao Đỏ", "Phường Tân Dân", "Phường Thái Học", "Phường Văn An", "Phường Văn Đức"],
        "Thị xã Kinh Môn": ["Phường An Lưu", "Phường An Phụ", "Phường An Sinh", "Phường Duy Tân", "Phường Hiến Thành", "Phường Hiệp An", "Phường Hiệp Sơn", "Phường Long Xuyên", "Phường Minh Tân", "Phường Phú Thứ", "Phường Tân Dân", "Phường Thái Thịnh", "Phường Thất Hùng"]
    },
    "Hưng Yên": {
        "TP. Hưng Yên": ["Phường An Tảo", "Phường Hiến Nam", "Phường Hồng Châu", "Phường Lam Sơn", "Phường Lê Lợi", "Phường Minh Khai", "Phường Quang Trung"],
        "Thị xã Mỹ Hào": ["Phường Bạch Sam", "Phường Bần Yên Nhân", "Phường Dị Sử", "Phường Nhân Hòa", "Phường Phan Đình Phùng", "Phường Phùng Chí Kiên", "Xã Cẩm Xá", "Xã Dương Quang", "Xã Hòa Phong", "Xã Hưng Long", "Xã Ngọc Lâm", "Xã Xuân Dục"],
        "Huyện Văn Giang": ["Thị trấn Văn Giang", "Xã Cửu Cao", "Xã Liên Nghĩa", "Xã Long Hưng", "Xã Mễ Sở", "Xã Nghĩa Trụ", "Xã Phụng Công", "Xã Tân Tiến", "Xã Thắng Lợi", "Xã Vĩnh Khúc", "Xã Xuân Quan"]
    },
    "Thái Nguyên": {
        "TP. Thái Nguyên": ["Phường Cam Giá", "Phường Chùa Hang", "Phường Đồng Bẩm", "Phường Đồng Quang", "Phường Gia Sàng", "Phường Hoàng Văn Thụ", "Phường Phan Đình Phùng", "Phường Quang Trung", "Phường Quang Vinh", "Phường Tân Lập", "Phường Tân Long", "Phường Tân Thành", "Phường Tân Thịnh", "Phường Thịnh Đán", "Phường Tích Lương", "Phường Trung Thành", "Phường Túc Duyên"],
        "TP. Sông Công": ["Phường Bách Quang", "Phường Cải Đan", "Phường Châu Sơn", "Phường Lương Sơn", "Phường Mỏ Chè", "Phường Phố Cò", "Phường Thắng Lợi"],
        "TP. Phổ Yên": ["Phường Ba Hàng", "Phường Bãi Bông", "Phường Bắc Sơn", "Phường Đắc Sơn", "Phường Đông Cao", "Phường Đồng Tiến", "Phường Hồng Tiến", "Phường Nam Tiến", "Phường Tân Hương", "Phường Tân Phú", "Phường Thuận Thành", "Phường Tiên Phong", "Phường Trung Thành"]
    },
    "Bình Dương": {
        "TP. Thủ Dầu Một": ["Phường Chánh Nghĩa", "Phường Định Hòa", "Phường Hiệp Thành", "Phường Phú Cường", "Phường Phú Hòa", "Phường Phú Lợi", "Phường Phú Mỹ", "Phường Tân An", "Phường Tương Bình Hiệp"],
        "TP. Dĩ An": ["Phường An Bình", "Phường Bình An", "Phường Bình Thắng", "Phường Dĩ An", "Phường Đông Hòa", "Phường Tân Bình", "Phường Tân Đông Hiệp"],
        "TP. Thuận An": ["Phường An Phú", "Phường Bình Chuẩn", "Phường Bình Hòa", "Phường Bình Nhâm", "Phường Hưng Định", "Phường Lái Thiêu", "Phường Thuận Giao", "Phường Vĩnh Phú"],
        "TP. Tân Uyên": ["Phường Hội Nghĩa", "Phường Khánh Bình", "Phường Phú Chánh", "Phường Tân Hiệp", "Phường Tân Phước Khánh", "Phường Tân Vĩnh Hiệp", "Phường Thái Hòa", "Phường Thạnh Phước", "Phường Uyên Hưng", "Phường Vĩnh Tân"],
        "TP. Bến Cát": ["Phường An Điền", "Phường An Tây", "Phường Chánh Phú Hòa", "Phường Hòa Lợi", "Phường Mỹ Phước", "Phường Tân Định", "Phường Thới Hòa"]
    },
    "Đồng Nai": {
        "TP. Biên Hòa": ["Phường An Bình", "Phường Bửu Long", "Phường Hố Nai", "Phường Quyết Thắng", "Phường Tân Hiệp", "Phường Tân Phong", "Phường Tân Tiến", "Phường Trảng Dài", "Phường Trung Dũng", "Phường Tam Hiệp", "Phường Long Bình"],
        "TP. Long Khánh": ["Phường Bảo Vinh", "Phường Bàu Sen", "Phường Phú Bình", "Phường Suối Tre", "Phường Xuân An", "Phường Xuân Bình", "Phường Xuân Hòa", "Phường Xuân Trung", "Phường Xuân Thanh"],
        "Huyện Long Thành": ["Thị trấn Long Thành", "Xã An Phước", "Xã Bàu Cạn", "Xã Bình An", "Xã Bình Sơn", "Xã Cẩm Đường", "Xã Lộc An", "Xã Long An", "Xã Long Đức", "Xã Long Phước", "Xã Phước Bình", "Xã Phước Thái", "Xã Tam An", "Xã Tân Hiệp"]
    }
};

// Danh sách tất cả 63 Tỉnh / Thành Phố tại Việt Nam
const ALL_VN_PROVINCES = [
    "Hà Nội", "TP. Hồ Chí Minh", "Đà Nẵng", "Hải Phòng", "Cần Thơ", 
    "An Giang", "Bà Rịa - Vũng Tàu", "Bắc Giang", "Bắc Kạn", "Bạc Liêu", "Bắc Ninh", "Bến Tre", "Bình Định", 
    "Bình Dương", "Bình Phước", "Bình Thuận", "Cà Mau", "Cao Bằng", "Đắk Lắk", "Đắk Nông", "Điện Biên", 
    "Đồng Nai", "Đồng Tháp", "Gia Lai", "Hà Giang", "Hà Nam", "Hà Tĩnh", "Hải Dương", "Hậu Giang", 
    "Hòa Bình", "Hưng Yên", "Khánh Hòa", "Kiên Giang", "Kon Tum", "Lai Châu", "Lâm Đồng", "Lạng Sơn", 
    "Lào Cai", "Long An", "Nam Định", "Nghệ An", "Ninh Bình", "Ninh Thuận", "Phú Thọ", "Phú Yên", 
    "Quảng Bình", "Quảng Nam", "Quảng Ngãi", "Quảng Ninh", "Quảng Trị", "Sóc Trăng", "Sơn La", "Tây Ninh", 
    "Thái Bình", "Thái Nguyên", "Thanh Hóa", "Thừa Thiên Huế", "Tiền Giang", "Trà Vinh", "Tuyên Quang", 
    "Vĩnh Long", "Vĩnh Phúc", "Yên Bái"
];

function initAddressDropdowns() {
    const provinceSelect = document.getElementById('newAddrProvince');
    const districtSelect = document.getElementById('newAddrDistrict');
    const wardSelect = document.getElementById('newAddrWard');
    if (!provinceSelect) return;

    // Reset province list
    provinceSelect.innerHTML = '<option value="">-- Chọn Tỉnh / Thành phố --</option>';
    ALL_VN_PROVINCES.forEach(p => {
        const opt = document.createElement('option');
        opt.value = p;
        opt.textContent = p;
        provinceSelect.appendChild(opt);
    });

    if (districtSelect) districtSelect.innerHTML = '<option value="">-- Chọn Quận / Huyện --</option>';
    if (wardSelect) wardSelect.innerHTML = '<option value="">-- Chọn Phường / Xã --</option>';
}

function onProvinceChange() {
    const provinceSelect = document.getElementById('newAddrProvince');
    const districtSelect = document.getElementById('newAddrDistrict');
    const wardSelect = document.getElementById('newAddrWard');

    if (!districtSelect || !provinceSelect) return;
    const provName = provinceSelect.value;

    districtSelect.innerHTML = '<option value="">-- Chọn Quận / Huyện --</option>';
    if (wardSelect) wardSelect.innerHTML = '<option value="">-- Chọn Phường / Xã --</option>';

    if (!provName) return;

    let districts = [];
    if (VN_LOCATIONS[provName]) {
        districts = Object.keys(VN_LOCATIONS[provName]);
    } else {
        // Fallback danh sách quận huyện chuẩn theo tên tỉnh
        const cleanName = provName.replace(/^(Tỉnh|TP\.|Thành phố)\s+/i, '').trim();
        districts = [
            `TP. ${cleanName}`,
            `Thị xã ${cleanName}`,
            `Huyện ${cleanName} Đông`,
            `Huyện ${cleanName} Tây`,
            `Huyện ${cleanName} Nam`,
            `Huyện ${cleanName} Bắc`
        ];
    }

    districts.forEach(d => {
        const opt = document.createElement('option');
        opt.value = d;
        opt.textContent = d;
        districtSelect.appendChild(opt);
    });
}

function onDistrictChange() {
    const provinceSelect = document.getElementById('newAddrProvince');
    const districtSelect = document.getElementById('newAddrDistrict');
    const wardSelect = document.getElementById('newAddrWard');

    if (!wardSelect || !districtSelect || !provinceSelect) return;
    const provName = provinceSelect.value;
    const distName = districtSelect.value;

    wardSelect.innerHTML = '<option value="">-- Chọn Phường / Xã --</option>';

    if (!provName || !distName) return;

    let wards = [];
    if (VN_LOCATIONS[provName] && VN_LOCATIONS[provName][distName]) {
        wards = VN_LOCATIONS[provName][distName];
    } else {
        // Fallback danh sách phường xã chuẩn
        const isTP = distName.startsWith('TP.') || distName.startsWith('Quận') || distName.startsWith('Thị xã');
        if (isTP) {
            wards = ["Phường 1", "Phường 2", "Phường 3", "Phường 4", "Phường 5", "Phường Trung Tâm", "Phường Tân Tiến", "Phường Hòa Bình"];
        } else {
            wards = ["Thị trấn Trung Tâm", "Xã Trung Tâm", "Xã Tân Tiến", "Xã Hòa Bình", "Xã Hưng Thịnh", "Xã Phú Cường", "Xã Minh Đức"];
        }
    }

    wards.forEach(w => {
        const opt = document.createElement('option');
        opt.value = w;
        opt.textContent = w;
        wardSelect.appendChild(opt);
    });
}

// Khởi tạo dropdown và listener khi tải trang
document.addEventListener('DOMContentLoaded', () => {
    initAddressDropdowns();
    setupAddressModalValidationListeners();
});

function showAddressModalAlert(msg) {
    const alertBox = document.getElementById('addressModalAlert');
    const alertText = document.getElementById('addressModalAlertText');
    if (alertText) {
        alertText.textContent = msg;
    }
    if (alertBox) {
        alertBox.style.display = 'flex';
        alertBox.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
    }
}

function hideAddressModalAlert() {
    const alertBox = document.getElementById('addressModalAlert');
    if (alertBox) {
        alertBox.style.display = 'none';
    }
}

function clearAddressInputErrors() {
    ['newAddrName', 'newAddrPhone', 'newAddrProvince', 'newAddrDistrict', 'newAddrWard', 'newAddrDetail'].forEach(id => {
        const el = document.getElementById(id);
        if (el) el.classList.remove('input-error');
    });
}

function setupAddressModalValidationListeners() {
    ['newAddrName', 'newAddrPhone', 'newAddrProvince', 'newAddrDistrict', 'newAddrWard', 'newAddrDetail'].forEach(id => {
        const el = document.getElementById(id);
        if (el) {
            el.addEventListener('input', () => {
                el.classList.remove('input-error');
            });
            el.addEventListener('change', () => {
                el.classList.remove('input-error');
            });
        }
    });
}

function closeAddAddressModal() {
    const modal = document.getElementById('addAddressModal');
    const backdrop = document.getElementById('addAddressModalBackdrop');
    if (modal) modal.style.display = 'none';
    if (backdrop) backdrop.style.display = 'none';
    hideAddressModalAlert();
    clearAddressInputErrors();
}

async function handleSaveNewAddress(e) {
    if (e && e.preventDefault) e.preventDefault();
    hideAddressModalAlert();
    clearAddressInputErrors();

    const editIdEl = document.getElementById('editAddressId');
    const addressId = editIdEl && editIdEl.value ? parseInt(editIdEl.value) : 0;

    const nameEl = document.getElementById('newAddrName');
    const phoneEl = document.getElementById('newAddrPhone');
    const provEl = document.getElementById('newAddrProvince');
    const distEl = document.getElementById('newAddrDistrict');
    const wardEl = document.getElementById('newAddrWard');
    const detailEl = document.getElementById('newAddrDetail');
    const isDefaultEl = document.getElementById('newAddrIsDefault');

    const recipientName = nameEl ? nameEl.value.trim() : '';
    const phone = phoneEl ? phoneEl.value.trim() : '';
    const province = provEl ? provEl.value.trim() : '';
    const district = distEl ? distEl.value.trim() : '';
    const ward = wardEl ? wardEl.value.trim() : '';
    const addressDetail = detailEl ? detailEl.value.trim() : '';
    const isDefault = isDefaultEl ? isDefaultEl.checked : false;

    // 1. Kiểm tra họ và tên người nhận
    if (!recipientName) {
        if (nameEl) {
            nameEl.classList.add('input-error');
            nameEl.focus();
        }
        showAddressModalAlert('Thông tin nhận hàng không hợp lệ hoặc chưa đầy đủ: Vui lòng nhập họ và tên người nhận!');
        return;
    }

    // 2. Kiểm tra số điện thoại
    if (!phone) {
        if (phoneEl) {
            phoneEl.classList.add('input-error');
            phoneEl.focus();
        }
        showAddressModalAlert('Thông tin nhận hàng không hợp lệ hoặc chưa đầy đủ: Vui lòng nhập số điện thoại nhận hàng!');
        return;
    }

    const cleanPhone = phone.replace(/[\s.-]/g, '');
    if (!/^[0-9]{9,11}$/.test(cleanPhone)) {
        if (phoneEl) {
            phoneEl.classList.add('input-error');
            phoneEl.focus();
        }
        showAddressModalAlert('Thông tin nhận hàng không hợp lệ hoặc chưa đầy đủ: Số điện thoại phải gồm 9-11 chữ số. Vui lòng kiểm tra và nhập lại số điện thoại!');
        return;
    }

    // 3. Kiểm tra Tỉnh / Thành phố
    if (!province) {
        if (provEl) {
            provEl.classList.add('input-error');
            provEl.focus();
        }
        showAddressModalAlert('Thông tin nhận hàng không hợp lệ hoặc chưa đầy đủ: Vui lòng chọn Tỉnh / Thành phố nhận hàng!');
        return;
    }

    // 4. Kiểm tra Quận / Huyện
    if (!district) {
        if (distEl) {
            distEl.classList.add('input-error');
            distEl.focus();
        }
        showAddressModalAlert('Thông tin nhận hàng không hợp lệ hoặc chưa đầy đủ: Vui lòng chọn Quận / Huyện nhận hàng!');
        return;
    }

    // 5. Kiểm tra Phường / Xã
    if (!ward) {
        if (wardEl) {
            wardEl.classList.add('input-error');
            wardEl.focus();
        }
        showAddressModalAlert('Thông tin nhận hàng không hợp lệ hoặc chưa đầy đủ: Vui lòng chọn Phường / Xã nhận hàng!');
        return;
    }

    // 6. Kiểm tra Địa chỉ chi tiết
    if (!addressDetail) {
        if (detailEl) {
            detailEl.classList.add('input-error');
            detailEl.focus();
        }
        showAddressModalAlert('Thông tin nhận hàng không hợp lệ hoặc chưa đầy đủ: Vui lòng nhập lại địa chỉ chi tiết (số nhà, tên đường...)!');
        return;
    }

    const btn = document.getElementById('btnSaveAddress');
    if (btn) btn.disabled = true;

    const payload = {
        id: addressId,
        recipientName,
        phone: cleanPhone,
        province,
        district,
        ward,
        addressDetail,
        isDefault
    };

    try {
        const res = await fetch('/api/checkout/address', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify(payload)
        });

        const data = await res.json();
        if (data && data.success && data.address) {
            const successMsg = addressId > 0 
                ? 'Đã cập nhật địa chỉ nhận hàng thành công!' 
                : 'Đã thêm địa chỉ nhận hàng thành công!';
            showToast(successMsg);
            closeAddAddressModal();
            // Tải lại danh sách địa chỉ và chọn địa chỉ vừa cập nhật/thêm mới
            await loadCheckoutInfo();
            selectAddress(data.address.id);
        } else {
            showAddressModalAlert(data.message || 'Thông tin nhận hàng không hợp lệ hoặc chưa đầy đủ. Vui lòng kiểm tra và nhập lại!');
        }
    } catch (err) {
        console.error('Lỗi lưu địa chỉ:', err);
        showAddressModalAlert('Lỗi kết nối khi lưu địa chỉ nhận hàng. Vui lòng thử lại!');
    } finally {
        if (btn) btn.disabled = false;
    }
}

/**
 * Modal hiển thị thông báo không đủ tồn kho
 */
function showStockWarningModal(message) {
    if (typeof showOutOfStockAlertModal === 'function') {
        showOutOfStockAlertModal(message);
        return;
    }
    alert(`⚠️ THÔNG BÁO TỒN KHO:\n${message}\n\nVui lòng vào lại giỏ hàng để điều chỉnh số lượng!`);
}

/**
 * Cập nhật giao diện khi đang ở chế độ MUA NGAY (1 sản phẩm duy nhất)
 */
function updateBuyNowUI(item) {
    if (!item) return;

    // 1. Cập nhật breadcrumb
    const breadcrumbCurrent = document.querySelector('.breadcrumb-current');
    if (breadcrumbCurrent) {
        breadcrumbCurrent.textContent = 'MUA NGAY';
    }
    const breadcrumbLinks = document.querySelectorAll('.breadcrumb-link');
    if (breadcrumbLinks.length >= 2) {
        breadcrumbLinks[1].href = `/book?id=${item.id}`;
        breadcrumbLinks[1].innerHTML = `<i class="fas fa-book-open"></i> SÁCH: ${escapeHtml(item.title.length > 25 ? item.title.substring(0, 25) + '...' : item.title)}`;
    }

    // 2. Cập nhật tiêu đề tóm tắt đơn hàng & badge số lượng
    const titleEl = document.getElementById('summaryTitleText');
    const titleIcon = document.querySelector('#summaryCardTitle i');
    if (titleEl) {
        titleEl.textContent = 'Sản Phẩm Mua Ngay';
    }
    if (titleIcon) {
        titleIcon.className = 'fas fa-bolt';
        titleIcon.style.color = '#f59e0b';
    }
    const countBadge = document.getElementById('summaryCountBadge');
    if (countBadge) {
        countBadge.classList.add('is-buynow');
    }
    const countEl = document.getElementById('summaryItemCount');
    if (countEl) {
        countEl.textContent = item.quantity || 1;
    }

    // Fallback nếu HTML cũ
    const summaryCardHeader = document.querySelector('.summary-card-header h3');
    if (summaryCardHeader && !titleEl) {
        summaryCardHeader.innerHTML = `<i class="fas fa-bolt" style="color: #f59e0b;"></i> Sản Phẩm Mua Ngay <span class="summary-count-badge is-buynow"><span id="summaryItemCount">${item.quantity || 1}</span> cuốn</span>`;
    }

    // 3. Đổi nút "Sửa giỏ" thành "Đổi sách khác"
    const linkEditCart = document.getElementById('linkEditCart') || document.querySelector('.link-edit-cart');
    if (linkEditCart) {
        linkEditCart.href = `/book?id=${item.id}`;
        linkEditCart.innerHTML = `<i class="fas fa-arrow-left"></i> Đổi sách khác`;
        linkEditCart.title = 'Quay lại chi tiết sách để chọn lại';
    }
}

/**
 * Hiển thị thông báo khi phiên Mua Ngay không hợp lệ hoặc đã kết thúc
 */
function renderEmptyBuyNowNotice() {
    const container = document.querySelector('.checkout-container');
    if (container) {
        container.innerHTML = `
            <div class="checkout-empty-cart-card">
                <div class="empty-icon"><i class="fas fa-circle-exclamation" style="color: #f59e0b;"></i></div>
                <h3>Không tìm thấy thông tin sản phẩm mua ngay!</h3>
                <p>Phiên mua ngay có thể đã hết hạn hoặc bạn vừa hoàn tất đặt hàng. Vui lòng chọn lại cuốn sách bạn muốn mua nhé.</p>
                <div style="margin-top: 20px;">
                    <a href="home" class="btn-cart-page-checkout" style="display: inline-block; width: auto; padding: 12px 30px; text-decoration: none;">
                        <i class="fas fa-reply"></i> Khám phá sách ngay
                    </a>
                </div>
            </div>
        `;
    }
}

/**
 * Hiển thị thông báo khi giỏ hàng trống
 */
function renderEmptyCartNotice() {
    const container = document.querySelector('.checkout-container');
    if (container) {
        container.innerHTML = `
            <div class="checkout-empty-cart-card">
                <div class="empty-icon"><i class="fas fa-bag-shopping"></i></div>
                <h3>Giỏ hàng của bạn đang trống!</h3>
                <p>Hãy dạo một vòng tiệm sách Bookora và chọn cho mình những cuốn sách ưng ý nhất trước khi đặt hàng nhé.</p>
                <div style="margin-top: 20px;">
                    <a href="home" class="btn-cart-page-checkout" style="display: inline-block; width: auto; padding: 12px 30px; text-decoration: none;">
                        <i class="fas fa-reply"></i> Khám phá sách ngay
                    </a>
                </div>
            </div>
        `;
    }
}

function setButtonLoading(btn, isLoading) {
    if (!btn) return;
    btn.disabled = isLoading;
    const txt = btn.querySelector('.btn-text');
    const sp = btn.querySelector('.btn-spinner');
    if (txt) txt.style.display = isLoading ? 'none' : 'inline-block';
    if (sp) sp.style.display = isLoading ? 'inline-block' : 'none';
}

function formatVNCurrency(val) {
    return new Intl.NumberFormat('vi-VN').format(Math.round(val || 0)) + ' đ';
}

function copyToClipboard(text) {
    navigator.clipboard.writeText(text).then(() => {
        showToast('Đã sao chép: ' + text);
    });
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
