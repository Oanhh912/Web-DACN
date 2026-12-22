/**
 * Bookora Admin - Hệ thống Quản lý Thông báo Nghiệp vụ Thời Gian Thực
 * Tự động cập nhật số lượng chưa đọc, hiển thị danh sách dropdown và điều hướng nghiệp vụ.
 */
(function() {
    'use strict';

    let unreadCount = 0;
    let notificationList = [];
    let pollingInterval = null;
    let isDropdownOpen = false;

    // Khởi tạo hệ thống thông báo khi DOM đã sẵn sàng
    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', initAdminNotifications);
    } else {
        initAdminNotifications();
    }

    function initAdminNotifications() {
        injectNotificationDropdown();
        bindBellEvents();
        fetchUnreadCount();
        
        // Polling định kỳ 15 giây một lần để phát hiện thông báo nghiệp vụ mới
        if (!pollingInterval) {
            pollingInterval = setInterval(fetchUnreadCount, 15000);
        }
    }

    // Đưa cấu trúc Dropdown thông báo vào DOM header
    function injectNotificationDropdown() {
        const bellBtn = document.querySelector('.header-btn-icon[title*="Thông báo"], .header-btn-icon[title*="thông báo"]');
        if (!bellBtn) return;

        // Bọc bellBtn trong một wrapper relative nếu chưa có
        let parent = bellBtn.parentElement;
        if (!parent.classList.contains('header-notification-wrapper')) {
            const wrapper = document.createElement('div');
            wrapper.className = 'header-notification-wrapper';
            wrapper.id = 'headerNotificationWrapper';
            parent.insertBefore(wrapper, bellBtn);
            wrapper.appendChild(bellBtn);
        }

        // Tạo phần tử badge số lượng nếu chưa có
        let badge = document.getElementById('adminNotificationBadge');
        if (!badge) {
            badge = document.createElement('span');
            badge.id = 'adminNotificationBadge';
            badge.className = 'notification-count-badge';
            badge.style.display = 'none';
            bellBtn.appendChild(badge);
        }

        // Ẩn dot cũ (nếu có) để thay bằng badge số lượng thật
        const oldDot = bellBtn.querySelector('.header-badge-dot');
        if (oldDot) oldDot.style.display = 'none';

        // Tạo dropdown container nếu chưa có
        let dropdown = document.getElementById('adminNotificationDropdown');
        if (!dropdown) {
            dropdown = document.createElement('div');
            dropdown.id = 'adminNotificationDropdown';
            dropdown.className = 'admin-notification-dropdown';
            dropdown.innerHTML = `
                <div class="notification-dropdown-header">
                    <div class="header-title-box">
                        <i class="fas fa-bell text-primary"></i>
                        <span class="header-title-text">Thông báo</span>
                        <span class="badge-unread-pill" id="unreadPill">0 mới</span>
                    </div>
                    <button type="button" class="btn-mark-all-read" id="btnMarkAllRead" title="Đánh dấu tất cả đã đọc">
                        <i class="fas fa-check-double"></i> Đã đọc tất cả
                    </button>
                </div>
                <div class="notification-dropdown-body" id="notificationDropdownBody">
                    <div class="notification-empty-state">
                        <i class="fas fa-spinner fa-spin"></i>
                        <p>Đang tải thông báo...</p>
                    </div>
                </div>
                <div class="notification-dropdown-footer">
                    <a href="/admin/orders" class="footer-link-action" id="footerViewAllLink">
                        <i class="fas fa-arrow-right"></i> Xem trang quản lý đơn hàng
                    </a>
                </div>
            `;
            document.getElementById('headerNotificationWrapper').appendChild(dropdown);
        }

        // Sự kiện Đánh dấu tất cả đã đọc
        const markAllBtn = document.getElementById('btnMarkAllRead');
        if (markAllBtn && !markAllBtn.dataset.bound) {
            markAllBtn.dataset.bound = 'true';
            markAllBtn.addEventListener('click', function(e) {
                e.stopPropagation();
                markAllAsRead();
            });
        }
    }

    // Gắn sự kiện click chuông và đóng khi click ra ngoài
    function bindBellEvents() {
        const bellBtn = document.querySelector('.header-btn-icon[title*="Thông báo"], .header-btn-icon[title*="thông báo"]');
        const dropdown = document.getElementById('adminNotificationDropdown');
        if (!bellBtn || !dropdown) return;

        bellBtn.onclick = function(e) {
            e.stopPropagation();
            toggleDropdown();
        };

        // Đóng dropdown khi click bên ngoài
        document.addEventListener('click', function(e) {
            if (isDropdownOpen && !dropdown.contains(e.target) && !bellBtn.contains(e.target)) {
                closeDropdown();
            }
        });

        // Đóng bằng phím Escape
        document.addEventListener('keydown', function(e) {
            if (e.key === 'Escape' && isDropdownOpen) {
                closeDropdown();
            }
        });
    }

    function toggleDropdown() {
        if (isDropdownOpen) {
            closeDropdown();
        } else {
            openDropdown();
        }
    }

    function openDropdown() {
        const dropdown = document.getElementById('adminNotificationDropdown');
        if (!dropdown) return;
        dropdown.classList.add('show');
        isDropdownOpen = true;
        fetchNotifications();
    }

    function closeDropdown() {
        const dropdown = document.getElementById('adminNotificationDropdown');
        if (!dropdown) return;
        dropdown.classList.remove('show');
        isDropdownOpen = false;
    }

    // Lấy số lượng thông báo chưa đọc
    async function fetchUnreadCount() {
        try {
            const res = await fetch('/api/admin/notifications/unread-count');
            if (res.ok) {
                const data = await res.json();
                if (data.success) {
                    updateBadge(data.unreadCount);
                }
            }
        } catch (e) {
            console.warn('[Admin Notifications] Không thể cập nhật số lượng thông báo:', e);
        }
    }

    function updateBadge(count) {
        unreadCount = count;
        const badge = document.getElementById('adminNotificationBadge');
        const pill = document.getElementById('unreadPill');

        if (pill) {
            pill.textContent = count > 0 ? (count > 99 ? '99+ mới' : `${count} mới`) : '0 mới';
            pill.style.display = count > 0 ? 'inline-block' : 'none';
        }

        if (!badge) return;
        if (count > 0) {
            badge.textContent = count > 99 ? '99+' : count;
            badge.style.display = 'flex';
        } else {
            badge.style.display = 'none';
        }
    }

    // Tải danh sách thông báo chi tiết
    async function fetchNotifications() {
        const bodyEl = document.getElementById('notificationDropdownBody');
        if (!bodyEl) return;

        bodyEl.innerHTML = `
            <div class="notification-loading-state">
                <i class="fas fa-circle-notch fa-spin"></i>
                <p>Đang tải dữ liệu thực tế...</p>
            </div>
        `;

        try {
            const res = await fetch('/api/admin/notifications?limit=25');
            if (!res.ok) throw new Error('Mã phản hồi HTTP: ' + res.status);
            const data = await res.json();
            if (data.success) {
                notificationList = data.notifications || [];
                updateBadge(data.unreadCount !== undefined ? data.unreadCount : 0);
                renderNotificationList(notificationList);
            } else {
                showErrorState('Không thể tải thông báo: ' + (data.message || 'Lỗi server'));
            }
        } catch (e) {
            showErrorState('Lỗi kết nối máy chủ khi tải thông báo.');
        }
    }

    function renderNotificationList(items) {
        const bodyEl = document.getElementById('notificationDropdownBody');
        if (!bodyEl) return;

        if (!items || items.length === 0) {
            bodyEl.innerHTML = `
                <div class="notification-empty-state">
                    <div class="empty-icon-wrap">
                        <i class="far fa-bell-slash"></i>
                    </div>
                    <p class="empty-title">Hiện chưa có thông báo nào</p>
                    <p class="empty-sub">Khi khách đặt hàng, hủy đơn, đánh giá hay gửi liên hệ, thông báo sẽ xuất hiện tại đây.</p>
                </div>
            `;
            return;
        }

        let html = '<div class="notification-items-list">';
        items.forEach(item => {
            const isUnread = !item.isRead;
            const meta = getNotificationMeta(item.type);
            const timeAgo = formatTimeAgo(item.createdAt);

            html += `
                <div class="notification-item ${isUnread ? 'is-unread' : 'is-read'}" 
                     data-id="${item.id}" 
                     data-link="${escapeHtml(item.link || '')}">
                    <div class="item-icon-box ${meta.badgeClass}">
                        <i class="${meta.icon}"></i>
                    </div>
                    <div class="item-content-box">
                        <div class="item-title-row">
                            <span class="item-title">${escapeHtml(item.title)}</span>
                            ${isUnread ? '<span class="item-unread-dot" title="Chưa đọc"></span>' : ''}
                        </div>
                        <p class="item-message">${escapeHtml(item.message)}</p>
                        <div class="item-footer-row">
                            <span class="item-type-tag ${meta.tagClass}">${meta.typeName}</span>
                            <span class="item-time"><i class="far fa-clock"></i> ${timeAgo}</span>
                        </div>
                    </div>
                </div>
            `;
        });
        html += '</div>';

        bodyEl.innerHTML = html;

        // Gắn sự kiện click cho từng item để đánh dấu đã đọc và điều hướng
        bodyEl.querySelectorAll('.notification-item').forEach(el => {
            el.addEventListener('click', async function() {
                const id = parseInt(this.dataset.id, 10);
                const link = this.dataset.link;
                await markSingleAsRead(id);
                if (link && link.trim() !== '') {
                    window.location.href = link;
                }
            });
        });
    }

    function showErrorState(msg) {
        const bodyEl = document.getElementById('notificationDropdownBody');
        if (!bodyEl) return;
        bodyEl.innerHTML = `
            <div class="notification-error-state">
                <i class="fas fa-exclamation-triangle"></i>
                <p>${escapeHtml(msg)}</p>
                <button type="button" class="btn-retry-fetch" onclick="window.fetchAdminNotifications()">Thử lại</button>
            </div>
        `;
    }

    async function markSingleAsRead(id) {
        try {
            const res = await fetch('/api/admin/notifications/mark-read', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ id: id })
            });
            if (res.ok) {
                const data = await res.json();
                if (data.success) {
                    updateBadge(data.unreadCount);
                    // Cập nhật giao diện của item vừa click
                    const itemEl = document.querySelector(`.notification-item[data-id="${id}"]`);
                    if (itemEl) {
                        itemEl.classList.remove('is-unread');
                        itemEl.classList.add('is-read');
                        const dot = itemEl.querySelector('.item-unread-dot');
                        if (dot) dot.remove();
                    }
                }
            }
        } catch (e) {
            console.error('Lỗi đánh dấu đã đọc:', e);
        }
    }

    async function markAllAsRead() {
        try {
            const res = await fetch('/api/admin/notifications/mark-all-read', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' }
            });
            if (res.ok) {
                const data = await res.json();
                if (data.success) {
                    updateBadge(0);
                    // Cập nhật toàn bộ item trên UI thành đã đọc
                    document.querySelectorAll('.notification-item.is-unread').forEach(el => {
                        el.classList.remove('is-unread');
                        el.classList.add('is-read');
                        const dot = el.querySelector('.item-unread-dot');
                        if (dot) dot.remove();
                    });
                }
            }
        } catch (e) {
            console.error('Lỗi đánh dấu tất cả đã đọc:', e);
        }
    }

    // Trả về icon, màu sắc và tên loại thông báo
    function getNotificationMeta(type) {
        switch (type) {
            case 'ORDER_NEW':
                return {
                    icon: 'fas fa-cart-shopping',
                    badgeClass: 'badge-order-new',
                    tagClass: 'tag-order-new',
                    typeName: 'Đơn hàng mới'
                };
            case 'ORDER_CANCEL':
                return {
                    icon: 'fas fa-ban',
                    badgeClass: 'badge-order-cancel',
                    tagClass: 'tag-order-cancel',
                    typeName: 'Yêu cầu hủy đơn'
                };
            case 'ORDER_RETURN':
                return {
                    icon: 'fas fa-rotate-left',
                    badgeClass: 'badge-stock-low',
                    tagClass: 'tag-stock-low',
                    typeName: 'Yêu cầu hoàn hàng'
                };
            case 'REVIEW_NEW':
                return {
                    icon: 'fas fa-star',
                    badgeClass: 'badge-review-new',
                    tagClass: 'tag-review-new',
                    typeName: 'Đánh giá mới'
                };
            case 'CONTACT_NEW':
                return {
                    icon: 'fas fa-envelope-open-text',
                    badgeClass: 'badge-contact-new',
                    tagClass: 'tag-contact-new',
                    typeName: 'Liên hệ khách'
                };
            case 'STOCK_LOW':
                return {
                    icon: 'fas fa-triangle-exclamation',
                    badgeClass: 'badge-stock-low',
                    tagClass: 'tag-stock-low',
                    typeName: 'Sắp hết hàng'
                };
            case 'STOCK_OUT':
                return {
                    icon: 'fas fa-boxes-stacked',
                    badgeClass: 'badge-stock-out',
                    tagClass: 'tag-stock-out',
                    typeName: 'Hết hàng'
                };
            default:
                return {
                    icon: 'fas fa-bell',
                    badgeClass: 'badge-general',
                    tagClass: 'tag-general',
                    typeName: 'Hệ thống'
                };
        }
    }

    function formatTimeAgo(dateStr) {
        if (!dateStr) return '';
        try {
            const past = new Date(dateStr.replace(' ', 'T')).getTime();
            const now = Date.now();
            const diffSec = Math.floor((now - past) / 1000);
            if (diffSec < 60) return 'Vừa xong';
            const diffMin = Math.floor(diffSec / 60);
            if (diffMin < 60) return `${diffMin} phút trước`;
            const diffHour = Math.floor(diffMin / 60);
            if (diffHour < 24) return `${diffHour} giờ trước`;
            const diffDay = Math.floor(diffHour / 24);
            if (diffDay < 7) return `${diffDay} ngày trước`;
            return dateStr.substring(0, 10);
        } catch (e) {
            return dateStr;
        }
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

    // Expose hàm ra window cho các thao tác ngoài
    window.fetchAdminNotifications = fetchNotifications;
    window.markAllAdminNotificationsAsRead = markAllAsRead;

    // Tự động kiểm tra URL query param khi vào trang /admin/orders hoặc /admin/books để mở đúng đối tượng
    handleDeepLinking();

    function handleDeepLinking() {
        const urlParams = new URLSearchParams(window.location.search);
        const orderCode = urlParams.get('orderCode');
        const bookId = urlParams.get('bookId');

        if (orderCode && typeof window.viewOrderDetail === 'function') {
            setTimeout(() => {
                window.viewOrderDetail(orderCode);
            }, 500);
        } else if (bookId && typeof window.viewBookDetail === 'function') {
            setTimeout(() => {
                window.viewBookDetail(parseInt(bookId, 10));
            }, 500);
        }
    }
})();
