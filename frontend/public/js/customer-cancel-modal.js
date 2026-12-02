/**
 * Bookora - Pop-up chọn lý do hủy đơn hàng dành cho Khách hàng
 * Hỗ trợ chọn các lý do phổ biến có sẵn và tùy chọn "Khác" để nhập lý do từ bàn phím.
 */
(function() {
    'use strict';

    const PRESET_REASONS = [
        'Tôi muốn thay đổi địa chỉ hoặc số điện thoại nhận hàng',
        'Tôi muốn thay đổi sản phẩm (số lượng, cuốn sách khác...)',
        'Tôi muốn thay đổi phương thức thanh toán hoặc áp thêm mã giảm giá',
        'Thời gian giao hàng dự kiến quá lâu',
        'Tôi tìm thấy lựa chọn phù hợp hơn',
        'Đổi ý, không còn nhu cầu mua nữa'
    ];

    let activeOrderCode = '';
    let activeOrderObj = null;
    let activeOnSuccess = null;

    /**
     * Kiểm tra điều kiện hủy đơn ở Frontend theo đúng 6 quy tắc nghiệp vụ Bookora.
     */
    function validateCustomerCancelEligibility(orderOrStatus) {
        if (!orderOrStatus) {
            return { allowed: false, code: 'NOT_FOUND', message: 'Không tìm thấy thông tin đơn hàng!' };
        }
        if (typeof orderOrStatus === 'string') {
            return { allowed: true, code: 'ELIGIBLE', message: 'Đủ điều kiện kiểm tra hủy đơn.' };
        }
        const order = orderOrStatus;
        const reqStatus = (order.cancelRequestStatus || 'NONE').toUpperCase();
        const st = (order.orderStatus || 'CHO_XAC_NHAN').toUpperCase();
        const handedOver = Boolean(order.handedOverCarrier);

        if (reqStatus === 'PENDING') {
            return {
                allowed: false,
                code: 'DUPLICATE_PENDING',
                message: 'Đơn hàng này đang có yêu cầu hủy chờ Admin xử lý. Vui lòng không gửi lại yêu cầu trùng lặp!'
            };
        }
        if (st === 'DA_HUY' || st === 'CANCELLED') {
            return {
                allowed: false,
                code: 'ALREADY_CANCELLED',
                message: 'Đơn hàng đã bị hủy trước đó, không thể gửi yêu cầu hủy lần nữa.'
            };
        }
        if (st === 'HOAN_THANH' || st === 'DA_GIAO' || st === 'DELIVERED') {
            return {
                allowed: false,
                code: 'ALREADY_DELIVERED',
                message: 'Đơn hàng đã giao thành công nên không thể hủy. Quý khách vui lòng sử dụng chức năng trả hàng/hoàn tiền hoặc liên hệ hỗ trợ nếu sản phẩm gặp vấn đề.'
            };
        }
        if (st === 'DA_BAN_GIAO' || st === 'DANG_GIAO' || st === 'SHIPPING' || handedOver) {
            return {
                allowed: false,
                code: 'IN_TRANSIT',
                message: 'Đơn hàng đã được bàn giao cho đơn vị vận chuyển / đang giao hàng nên không thể hủy trực tiếp. Vui lòng liên hệ bộ phận hỗ trợ (Hotline: 1900 6868 hoặc trang Liên hệ) để được hỗ trợ.'
            };
        }
        if (st === 'CHO_XAC_NHAN' || st === 'PENDING' || st === 'DANG_XU_LY' || st === 'DANG_CHUAN_BI') {
            return {
                allowed: true,
                code: 'ELIGIBLE',
                message: 'Đơn hàng đủ điều kiện gửi yêu cầu hủy.'
            };
        }
        return { allowed: false, code: 'INVALID_STATUS', message: 'Không thể hủy đơn hàng ở trạng thái hiện tại.' };
    }

    function notifyCancelBlocked(msg) {
        if (typeof showToast === 'function') {
            showToast(msg, 'error');
        } else {
            alert(msg);
        }
    }

    function ensureCancelModalDOM() {
        if (document.getElementById('customerCancelOrderModal')) return;

        const backdrop = document.createElement('div');
        backdrop.id = 'customerCancelOrderModal';
        backdrop.className = 'cust-cancel-backdrop';
        backdrop.style.display = 'none';

        const reasonsHtml = PRESET_REASONS.map((text, idx) => `
            <label class="cust-cancel-option">
                <input type="radio" name="custCancelReasonRadio" value="${escapeHtml(text)}" onchange="onCustCancelReasonChange(this.value)">
                <span class="cust-cancel-radio-custom"></span>
                <span class="cust-cancel-option-text">${escapeHtml(text)}</span>
            </label>
        `).join('') + `
            <label class="cust-cancel-option cust-cancel-option-other">
                <input type="radio" name="custCancelReasonRadio" value="__OTHER__" onchange="onCustCancelReasonChange(this.value)">
                <span class="cust-cancel-radio-custom"></span>
                <span class="cust-cancel-option-text">Khác (nhập lý do cụ thể)</span>
            </label>
        `;

        backdrop.innerHTML = `
            <div class="cust-cancel-dialog" role="dialog" aria-modal="true" aria-labelledby="custCancelModalTitle" onclick="event.stopPropagation()">
                <div class="cust-cancel-header">
                    <div class="cust-cancel-title-wrap">
                        <div class="cust-cancel-icon-badge">
                            <i class="fas fa-ban"></i>
                        </div>
                        <div>
                            <h3 id="custCancelModalTitle" class="cust-cancel-title">Yêu cầu hủy đơn hàng <span id="custCancelOrderCodeLabel"></span></h3>
                            <p class="cust-cancel-subtitle">Chọn lý do hủy đơn để gửi yêu cầu đến Admin Bookora xem xét</p>
                        </div>
                    </div>
                    <button type="button" class="cust-cancel-close" onclick="closeCustomerCancelOrderModal()" aria-label="Đóng">
                        <i class="fas fa-times"></i>
                    </button>
                </div>

                <div class="cust-cancel-body">
                    <div id="custCancelOnlineRefundNote" style="display: none; background: #eff6ff; border: 1px solid #bfdbfe; color: #1e40af; padding: 10px 12px; border-radius: 8px; font-size: 12.5px; margin-bottom: 12px; line-height: 1.45;">
                        <i class="fas fa-circle-info"></i> <strong>Thanh toán trực tuyến:</strong> Nếu Admin chấp nhận yêu cầu hủy, hệ thống sẽ hoàn lại <strong id="custCancelRefundAmountText"></strong> về giao dịch thanh toán của bạn.
                    </div>
                    <div class="cust-cancel-alert" id="custCancelAlert" style="display: none;"></div>
                    <div class="cust-cancel-options-list" id="custCancelOptionsList">
                        ${reasonsHtml}
                    </div>
                    <div class="cust-cancel-custom-wrap" id="custCancelCustomWrap" style="display: none;">
                        <label for="custCancelCustomInput" class="cust-cancel-custom-label">
                            Nhập lý do hủy đơn hàng của bạn <span style="color:#dc2626;">*</span>
                        </label>
                        <textarea id="custCancelCustomInput" class="cust-cancel-custom-textarea" rows="3" maxlength="300" placeholder="Ví dụ: Mình đặt nhầm đầu sách hoặc muốn ghép đơn hàng mới..."></textarea>
                    </div>
                </div>

                <div class="cust-cancel-footer">
                    <button type="button" class="cust-cancel-btn-keep" onclick="closeCustomerCancelOrderModal()">
                        Quay lại
                    </button>
                    <button type="button" class="cust-cancel-btn-confirm" id="custCancelConfirmBtn" onclick="submitCustomerCancelOrder()">
                        <i class="fas fa-paper-plane"></i> Gửi yêu cầu hủy
                    </button>
                </div>
            </div>
        `;

        backdrop.addEventListener('click', function() {
            closeCustomerCancelOrderModal();
        });

        document.addEventListener('keydown', function(e) {
            if (e.key === 'Escape') {
                const modal = document.getElementById('customerCancelOrderModal');
                if (modal && modal.style.display === 'flex') {
                    closeCustomerCancelOrderModal();
                }
            }
        });

        document.body.appendChild(backdrop);
    }

    function openCustomerCancelOrderModal(orderOrCode, onSuccess) {
        if (!orderOrCode) return;

        const isObj = typeof orderOrCode === 'object';
        const orderObj = isObj ? orderOrCode : null;
        const orderCode = isObj ? orderOrCode.orderCode : orderOrCode;
        if (!orderCode) return;

        if (orderObj) {
            const elig = validateCustomerCancelEligibility(orderObj);
            if (!elig.allowed) {
                notifyCancelBlocked(elig.message);
                return;
            }
        }

        ensureCancelModalDOM();

        activeOrderCode = orderCode;
        activeOrderObj = orderObj;
        activeOnSuccess = typeof onSuccess === 'function' ? onSuccess : null;

        const codeLabel = document.getElementById('custCancelOrderCodeLabel');
        if (codeLabel) codeLabel.textContent = '#' + orderCode;

        const refundNoteEl = document.getElementById('custCancelOnlineRefundNote');
        const refundAmtEl = document.getElementById('custCancelRefundAmountText');
        if (refundNoteEl) {
            const payCode = orderObj && orderObj.paymentMethodCode ? String(orderObj.paymentMethodCode).toUpperCase() : 'COD';
            const payStatus = orderObj && orderObj.paymentStatus ? String(orderObj.paymentStatus).toUpperCase() : '';
            const isOnlinePaid = payCode !== 'COD' && (payStatus === 'PAID' || payStatus === 'DA_THANH_TOAN');
            if (isOnlinePaid) {
                if (refundAmtEl) refundAmtEl.textContent = orderObj.formattedTotal || '100% giá trị đơn hàng';
                refundNoteEl.style.display = 'block';
            } else {
                refundNoteEl.style.display = 'none';
            }
        }

        const alertEl = document.getElementById('custCancelAlert');
        if (alertEl) {
            alertEl.style.display = 'none';
            alertEl.textContent = '';
        }

        const radios = document.querySelectorAll('input[name="custCancelReasonRadio"]');
        radios.forEach(r => { r.checked = false; });

        const customWrap = document.getElementById('custCancelCustomWrap');
        if (customWrap) customWrap.style.display = 'none';

        const customInput = document.getElementById('custCancelCustomInput');
        if (customInput) customInput.value = '';

        const btn = document.getElementById('custCancelConfirmBtn');
        if (btn) {
            btn.disabled = false;
            btn.innerHTML = '<i class="fas fa-paper-plane"></i> Gửi yêu cầu hủy';
        }

        const modal = document.getElementById('customerCancelOrderModal');
        if (modal) modal.style.display = 'flex';
    }

    function closeCustomerCancelOrderModal() {
        const modal = document.getElementById('customerCancelOrderModal');
        if (modal) modal.style.display = 'none';
    }

    function onCustCancelReasonChange(val) {
        const alertEl = document.getElementById('custCancelAlert');
        if (alertEl) alertEl.style.display = 'none';

        const customWrap = document.getElementById('custCancelCustomWrap');
        const customInput = document.getElementById('custCancelCustomInput');
        if (val === '__OTHER__') {
            if (customWrap) customWrap.style.display = 'block';
            if (customInput) setTimeout(() => customInput.focus(), 60);
        } else {
            if (customWrap) customWrap.style.display = 'none';
        }
    }

    function showCancelModalError(msg) {
        const alertEl = document.getElementById('custCancelAlert');
        if (!alertEl) return;
        alertEl.innerHTML = `<i class="fas fa-circle-exclamation"></i> <span>${escapeHtml(msg)}</span>`;
        alertEl.style.display = 'flex';
    }

    async function submitCustomerCancelOrder() {
        if (activeOrderObj) {
            const elig = validateCustomerCancelEligibility(activeOrderObj);
            if (!elig.allowed) {
                showCancelModalError(elig.message);
                return;
            }
        }

        const checked = document.querySelector('input[name="custCancelReasonRadio"]:checked');
        if (!checked) {
            showCancelModalError('Vui lòng chọn một lý do hủy đơn hàng!');
            return;
        }

        let finalReason = checked.value;
        if (finalReason === '__OTHER__') {
            const customInput = document.getElementById('custCancelCustomInput');
            const customVal = customInput ? customInput.value.trim() : '';
            if (!customVal) {
                showCancelModalError('Vui lòng nhập lý do hủy đơn hàng của bạn!');
                if (customInput) customInput.focus();
                return;
            }
            finalReason = customVal;
        }

        const btn = document.getElementById('custCancelConfirmBtn');
        if (btn) {
            btn.disabled = true;
            btn.innerHTML = '<i class="fas fa-spinner fa-spin"></i> Đang gửi...';
        }

        try {
            const res = await fetch('/api/orders/cancel', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    orderCode: activeOrderCode,
                    reason: finalReason
                })
            });
            const data = await res.json();
            if (data && data.success) {
                closeCustomerCancelOrderModal();
                if (typeof showToast === 'function') {
                    showToast('✅ ' + (data.message || 'Đã gửi yêu cầu hủy đơn hàng thành công!'));
                } else {
                    alert(data.message || 'Đã gửi yêu cầu hủy đơn hàng thành công!');
                }
                if (activeOnSuccess) {
                    await activeOnSuccess(data);
                }
            } else {
                showCancelModalError((data && data.message) || 'Không thể hủy đơn hàng ở trạng thái hiện tại.');
                if (btn) {
                    btn.disabled = false;
                    btn.innerHTML = '<i class="fas fa-paper-plane"></i> Gửi yêu cầu hủy';
                }
            }
        } catch (err) {
            console.error('Lỗi hủy đơn hàng:', err);
            showCancelModalError('Không thể kết nối đến máy chủ. Vui lòng thử lại!');
            if (btn) {
                btn.disabled = false;
                btn.innerHTML = '<i class="fas fa-paper-plane"></i> Gửi yêu cầu hủy';
            }
        }
    }

    function escapeHtml(str) {
        if (!str) return '';
        return String(str)
            .replace(/&/g, '&amp;')
            .replace(/</g, '&lt;')
            .replace(/>/g, '&gt;')
            .replace(/"/g, '&quot;');
    }

    window.validateCustomerCancelEligibility = validateCustomerCancelEligibility;
    window.openCustomerCancelOrderModal = openCustomerCancelOrderModal;
    window.closeCustomerCancelOrderModal = closeCustomerCancelOrderModal;
    window.onCustCancelReasonChange = onCustCancelReasonChange;
    window.submitCustomerCancelOrder = submitCustomerCancelOrder;
})();
