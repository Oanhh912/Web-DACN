/**
 * Bookora - Pop-up gửi yêu cầu Hoàn hàng / Hoàn tiền cho Khách hàng sau khi đã nhận đơn hàng
 */
(function() {
    'use strict';

    const PRESET_RETURN_REASONS = [
        'Sách bị rách, móp méo hoặc hư hỏng trong quá trình vận chuyển',
        'Sách bị lỗi in ấn (thiếu trang, mờ chữ, in ngược, bung gáy)',
        'Giao nhầm tựa sách hoặc thiếu số lượng sản phẩm',
        'Sản phẩm không đúng với mô tả trên website'
    ];

    let activeReturnOrderCode = '';
    let activeReturnOrderObj = null;
    let activeReturnOnSuccess = null;
    let uploadedReturnImageUrls = [];

    function injectReturnModalStyles() {
        if (document.getElementById('custReturnModalStyles')) return;
        const style = document.createElement('style');
        style.id = 'custReturnModalStyles';
        style.textContent = `
            .cust-return-backdrop { position: fixed; inset: 0; background: rgba(15, 23, 42, 0.58); backdrop-filter: blur(3px); z-index: 10050; display: none; align-items: center; justify-content: center; padding: 16px; }
            .cust-return-dialog { background: #fff; width: 100%; max-width: 560px; border-radius: 16px; overflow: hidden; box-shadow: 0 24px 48px rgba(15, 23, 42, 0.25); max-height: 92vh; display: flex; flex-direction: column; }
            .cust-return-header { padding: 18px 22px; background: linear-gradient(135deg, #fffbeb 0%, #fff 100%); border-bottom: 1px solid #fde68a; display: flex; align-items: flex-start; justify-content: space-between; gap: 12px; }
            .cust-return-title-wrap { display: flex; align-items: center; gap: 12px; }
            .cust-return-icon { width: 42px; height: 42px; border-radius: 12px; background: #fef3c7; color: #d97706; display: flex; align-items: center; justify-content: center; font-size: 18px; flex-shrink: 0; }
            .cust-return-title { margin: 0; font-size: 17px; font-weight: 800; color: #0f172a; }
            .cust-return-sub { margin: 3px 0 0; font-size: 13px; color: #64748b; }
            .cust-return-close { border: none; background: transparent; font-size: 20px; color: #64748b; cursor: pointer; padding: 4px 8px; }
            .cust-return-body { padding: 18px 22px; overflow-y: auto; display: flex; flex-direction: column; gap: 14px; }
            .cust-return-type-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
            .cust-return-type-card { border: 1.5px solid #e2e8f0; border-radius: 10px; padding: 11px 12px; cursor: pointer; display: flex; align-items: flex-start; gap: 10px; transition: all 0.15s; background: #fff; }
            .cust-return-type-card.selected { border-color: #d97706; background: #fffbeb; }
            .cust-return-type-card input { margin-top: 3px; accent-color: #d97706; }
            .cust-return-section-label { display: block; font-size: 13px; font-weight: 700; color: #1e293b; margin-bottom: 6px; }
            .cust-return-reason-item { display: flex; align-items: center; gap: 10px; padding: 9px 12px; border: 1px solid #e2e8f0; border-radius: 8px; cursor: pointer; font-size: 13.5px; color: #334155; margin-bottom: 6px; }
            .cust-return-reason-item:hover { background: #f8fafc; }
            .cust-return-reason-item input { accent-color: #d97706; }
            .cust-return-input, .cust-return-textarea { width: 100%; padding: 10px 12px; border: 1px solid #cbd5e1; border-radius: 8px; font-size: 13.5px; font-family: inherit; box-sizing: border-box; outline: none; }
            .cust-return-input:focus, .cust-return-textarea:focus { border-color: #d97706; box-shadow: 0 0 0 3px rgba(217, 119, 6, 0.12); }
            .cust-return-thumbs { display: flex; gap: 10px; flex-wrap: wrap; margin-top: 8px; }
            .cust-return-thumb-item { position: relative; width: 68px; height: 68px; border-radius: 8px; overflow: hidden; border: 1px solid #cbd5e1; }
            .cust-return-thumb-item img { width: 100%; height: 100%; object-fit: cover; }
            .cust-return-thumb-remove { position: absolute; top: 2px; right: 2px; width: 20px; height: 20px; border-radius: 50%; border: none; background: rgba(15,23,42,0.75); color: #fff; font-size: 11px; cursor: pointer; display: flex; align-items: center; justify-content: center; }
            .cust-return-alert { display: none; padding: 10px 12px; border-radius: 8px; background: #fef2f2; border: 1px solid #fecaca; color: #991b1b; font-size: 13px; align-items: center; gap: 8px; }
            .cust-return-footer { padding: 14px 22px; background: #f8fafc; border-top: 1px solid #e2e8f0; display: flex; justify-content: flex-end; gap: 10px; }
            .cust-return-btn-back { padding: 9px 16px; border-radius: 8px; border: 1px solid #cbd5e1; background: #fff; color: #334155; font-weight: 600; font-size: 13.5px; cursor: pointer; }
            .cust-return-btn-submit { padding: 9px 18px; border-radius: 8px; border: none; background: linear-gradient(135deg, #f59e0b 0%, #d97706 100%); color: #fff; font-weight: 700; font-size: 13.5px; cursor: pointer; display: inline-flex; align-items: center; gap: 6px; }
        `;
        document.head.appendChild(style);
    }

    function validateCustomerReturnEligibility(order) {
        if (!order || typeof order !== 'object') {
            return { allowed: false, code: 'NOT_FOUND', message: 'Không tìm thấy thông tin đơn hàng!' };
        }
        const st = (order.orderStatus || '').toUpperCase();
        const retSt = (order.returnRequestStatus || 'NONE').toUpperCase();

        if (retSt === 'PENDING') {
            return {
                allowed: false,
                code: 'DUPLICATE_RETURN_PENDING',
                message: 'Đơn hàng này đang có yêu cầu hoàn hàng chờ Admin xử lý. Vui lòng không gửi lại yêu cầu trùng lặp!'
            };
        }
        if (st === 'DA_HOAN_HANG' || retSt === 'APPROVED') {
            return {
                allowed: false,
                code: 'ALREADY_RETURNED',
                message: 'Đơn hàng này đã được chấp nhận hoàn hàng / hoàn tiền trước đó.'
            };
        }
        if (st === 'DA_HUY' || st === 'CANCELLED') {
            return {
                allowed: false,
                code: 'ORDER_CANCELLED',
                message: 'Đơn hàng đã bị hủy, không thể gửi yêu cầu hoàn hàng.'
            };
        }
        if (st !== 'HOAN_THANH' && st !== 'DA_GIAO' && st !== 'DELIVERED') {
            return {
                allowed: false,
                code: 'NOT_DELIVERED',
                message: 'Chỉ đơn hàng đã giao thành công mới được gửi yêu cầu hoàn hàng / hoàn tiền.'
            };
        }
        if (order.canRequestReturn === false && order.returnEligibilityMessage) {
            return {
                allowed: false,
                code: order.returnEligibilityCode || 'INELIGIBLE',
                message: order.returnEligibilityMessage
            };
        }
        // Kiểm tra ràng buộc thời gian hoàn hàng tối đa 3 ngày (72 giờ) kể từ khi nhận hàng
        const refDateStr = (order.deliveredAt || order.createdAt || '').trim();
        if (refDateStr) {
            const parsed = new Date(refDateStr.replace(' ', 'T'));
            if (!isNaN(parsed.getTime())) {
                const deadlineMs = parsed.getTime() + 3 * 24 * 60 * 60 * 1000;
                if (Date.now() > deadlineMs) {
                    return {
                        allowed: false,
                        code: 'OUT_OF_RETURN_WINDOW',
                        message: 'Đơn hàng đã quá thời hạn 3 ngày kể từ khi nhận hàng, không thể gửi yêu cầu hoàn hàng / hoàn tiền.'
                    };
                }
            }
        }
        return { allowed: true, code: 'ELIGIBLE', message: 'Đơn hàng đủ điều kiện gửi yêu cầu hoàn hàng / hoàn tiền.' };
    }

    function notifyReturnBlocked(msg) {
        if (typeof showToast === 'function') {
            showToast(msg, 'error');
        } else {
            alert(msg);
        }
    }

    function ensureReturnModalDOM() {
        injectReturnModalStyles();
        if (document.getElementById('customerReturnOrderModal')) return;

        const backdrop = document.createElement('div');
        backdrop.id = 'customerReturnOrderModal';
        backdrop.className = 'cust-return-backdrop';

        const reasonsHtml = PRESET_RETURN_REASONS.map(r => `
            <label class="cust-return-reason-item">
                <input type="radio" name="custReturnReasonRadio" value="${escapeHtml(r)}" onchange="onCustReturnReasonChange(this.value)">
                <span>${escapeHtml(r)}</span>
            </label>
        `).join('') + `
            <label class="cust-return-reason-item">
                <input type="radio" name="custReturnReasonRadio" value="__OTHER__" onchange="onCustReturnReasonChange(this.value)">
                <span>Khác (nhập lý do cụ thể bên dưới)</span>
            </label>
        `;

        backdrop.innerHTML = `
            <div class="cust-return-dialog" role="dialog" aria-modal="true" onclick="event.stopPropagation()">
                <div class="cust-return-header">
                    <div class="cust-return-title-wrap">
                        <div class="cust-return-icon"><i class="fas fa-rotate-left"></i></div>
                        <div>
                            <h3 class="cust-return-title">Yêu cầu hoàn hàng <span id="custReturnOrderCodeLabel" style="color:#d97706;"></span></h3>
                            <p class="cust-return-sub">Chỉ hỗ trợ yêu cầu hoàn hàng trong vòng 3 ngày kể từ khi nhận được đơn hàng</p>
                        </div>
                    </div>
                    <button type="button" class="cust-return-close" onclick="closeCustomerReturnOrderModal()">&times;</button>
                </div>

                <div class="cust-return-body">
                    <div id="custReturnAlert" class="cust-return-alert"></div>

                    <div>
                        <span class="cust-return-section-label">1. Hình thức mong muốn <span style="color:#dc2626;">*</span></span>
                        <div class="cust-return-type-grid">
                            <label class="cust-return-type-card selected" id="retTypeCardRefund">
                                <input type="radio" name="custReturnType" value="REFUND" checked onchange="onCustReturnTypeChange(this.value)">
                                <div>
                                    <div style="font-weight:700; font-size:13.5px; color:#0f172a;">Trả hàng &amp; Hoàn tiền</div>
                                    <div style="font-size:12px; color:#64748b; margin-top:2px;">Hoàn lại <strong id="custReturnOrderTotalLabel">--</strong></div>
                                </div>
                            </label>
                            <label class="cust-return-type-card" id="retTypeCardExchange">
                                <input type="radio" name="custReturnType" value="EXCHANGE" onchange="onCustReturnTypeChange(this.value)">
                                <div>
                                    <div style="font-weight:700; font-size:13.5px; color:#0f172a;">Đổi sản phẩm mới 1-1</div>
                                    <div style="font-size:12px; color:#64748b; margin-top:2px;">Miễn phí gửi đổi sách mới</div>
                                </div>
                            </label>
                        </div>
                    </div>

                    <div>
                        <span class="cust-return-section-label">2. Lý do hoàn hàng <span style="color:#dc2626;">*</span></span>
                        ${reasonsHtml}
                        <div id="custReturnCustomWrap" style="display:none; margin-top:8px;">
                            <textarea id="custReturnCustomInput" class="cust-return-textarea" rows="3" maxlength="400" placeholder="Mô tả chi tiết tình trạng sách hoặc vấn đề gặp phải..."></textarea>
                        </div>
                    </div>

                    <div id="custReturnRefundInfoWrap">
                        <label for="custReturnRefundInput" class="cust-return-section-label">
                            3. Thông tin nhận tiền hoàn <span id="custReturnRefundReqMark" style="color:#dc2626;">*</span>
                        </label>
                        <input type="text" id="custReturnRefundInput" class="cust-return-input" maxlength="250" placeholder="VD: Vietcombank - 0123456789 - NGUYEN VAN A (hoặc MoMo 0912...)">
                        <small id="custReturnRefundHint" style="display:block; margin-top:4px; font-size:12px; color:#64748b;"></small>
                    </div>

                    <div>
                        <span class="cust-return-section-label">4. Ảnh minh chứng tình trạng sách (tối đa 3 ảnh)</span>
                        <input type="file" id="custReturnImagesInput" accept="image/*" multiple style="display:none;" onchange="handleReturnImagesSelect(this)">
                        <button type="button" onclick="document.getElementById('custReturnImagesInput').click()" style="background:#f8fafc; border:1px dashed #cbd5e1; color:#334155; padding:8px 14px; border-radius:8px; font-size:13px; font-weight:600; cursor:pointer; display:inline-flex; align-items:center; gap:6px;">
                            <i class="fas fa-camera"></i> Chọn ảnh từ máy tính
                        </button>
                        <span id="custReturnImgStatus" style="font-size:12px; color:#64748b; margin-left:8px;"></span>
                        <div id="custReturnThumbsWrap" class="cust-return-thumbs"></div>
                    </div>
                </div>

                <div class="cust-return-footer">
                    <button type="button" class="cust-return-btn-back" onclick="closeCustomerReturnOrderModal()">Quay lại</button>
                    <button type="button" class="cust-return-btn-submit" id="custReturnSubmitBtn" onclick="submitCustomerReturnOrder()">
                        <i class="fas fa-paper-plane"></i> Gửi yêu cầu hoàn hàng
                    </button>
                </div>
            </div>
        `;

        backdrop.addEventListener('click', closeCustomerReturnOrderModal);
        document.body.appendChild(backdrop);
    }

    function openCustomerReturnOrderModal(orderObj, onSuccess) {
        if (!orderObj || !orderObj.orderCode) return;
        const elig = validateCustomerReturnEligibility(orderObj);
        if (!elig.allowed) {
            notifyReturnBlocked(elig.message);
            return;
        }

        ensureReturnModalDOM();
        activeReturnOrderObj = orderObj;
        activeReturnOrderCode = orderObj.orderCode;
        activeReturnOnSuccess = typeof onSuccess === 'function' ? onSuccess : null;
        uploadedReturnImageUrls = [];

        document.getElementById('custReturnOrderCodeLabel').textContent = '#' + orderObj.orderCode;
        document.getElementById('custReturnOrderTotalLabel').textContent = orderObj.formattedTotal || '100% đơn hàng';

        const alertEl = document.getElementById('custReturnAlert');
        alertEl.style.display = 'none';
        alertEl.textContent = '';

        document.querySelector('input[name="custReturnType"][value="REFUND"]').checked = true;
        onCustReturnTypeChange('REFUND');

        document.querySelectorAll('input[name="custReturnReasonRadio"]').forEach(r => r.checked = false);
        document.getElementById('custReturnCustomWrap').style.display = 'none';
        document.getElementById('custReturnCustomInput').value = '';
        document.getElementById('custReturnRefundInput').value = '';
        document.getElementById('custReturnThumbsWrap').innerHTML = '';
        document.getElementById('custReturnImgStatus').textContent = '';

        const payCode = (orderObj.paymentMethodCode || 'COD').toUpperCase();
        const paySt = (orderObj.paymentStatus || '').toUpperCase();
        const isOnlinePaid = payCode !== 'COD' && (paySt === 'PAID' || paySt === 'DA_THANH_TOAN');
        const reqMark = document.getElementById('custReturnRefundReqMark');
        const hint = document.getElementById('custReturnRefundHint');
        if (isOnlinePaid) {
            reqMark.style.display = 'none';
            hint.textContent = 'Đơn thanh toán trực tuyến: có thể để trống để hoàn tự động về phương thức thanh toán ban đầu.';
        } else {
            reqMark.style.display = 'inline';
            hint.textContent = 'Đơn COD: vui lòng nhập tên ngân hàng, số tài khoản và chủ tài khoản để nhận tiền hoàn.';
        }

        const btn = document.getElementById('custReturnSubmitBtn');
        btn.disabled = false;
        btn.innerHTML = '<i class="fas fa-paper-plane"></i> Gửi yêu cầu hoàn hàng';

        document.getElementById('customerReturnOrderModal').style.display = 'flex';
    }

    function closeCustomerReturnOrderModal() {
        const modal = document.getElementById('customerReturnOrderModal');
        if (modal) modal.style.display = 'none';
    }

    function onCustReturnTypeChange(val) {
        const refundCard = document.getElementById('retTypeCardRefund');
        const exchangeCard = document.getElementById('retTypeCardExchange');
        const refundWrap = document.getElementById('custReturnRefundInfoWrap');
        if (val === 'EXCHANGE') {
            refundCard.classList.remove('selected');
            exchangeCard.classList.add('selected');
            refundWrap.style.display = 'none';
        } else {
            refundCard.classList.add('selected');
            exchangeCard.classList.remove('selected');
            refundWrap.style.display = 'block';
        }
    }

    function onCustReturnReasonChange(val) {
        document.getElementById('custReturnAlert').style.display = 'none';
        const customWrap = document.getElementById('custReturnCustomWrap');
        const customInput = document.getElementById('custReturnCustomInput');
        if (val === '__OTHER__') {
            customWrap.style.display = 'block';
            setTimeout(() => customInput.focus(), 60);
        } else {
            customWrap.style.display = 'none';
        }
    }

    async function handleReturnImagesSelect(input) {
        if (!input.files || input.files.length === 0) return;
        const files = Array.from(input.files).slice(0, 3 - uploadedReturnImageUrls.length);
        const statusEl = document.getElementById('custReturnImgStatus');

        for (const file of files) {
            if (file.size > 5 * 1024 * 1024) {
                showReturnModalError('Mỗi ảnh minh chứng tối đa 5MB!');
                continue;
            }
            statusEl.textContent = 'Đang tải ảnh lên...';
            const dataUrl = await new Promise((resolve) => {
                const reader = new FileReader();
                reader.onload = e => resolve(e.target.result);
                reader.readAsDataURL(file);
            });
            try {
                const res = await fetch('/api/orders/return-upload-image', {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ imageData: dataUrl })
                });
                const data = await res.json();
                if (data.success && data.imageUrl) {
                    uploadedReturnImageUrls.push(data.imageUrl);
                } else {
                    showReturnModalError(data.message || 'Không thể tải ảnh minh chứng.');
                }
            } catch (e) {
                showReturnModalError('Lỗi tải ảnh minh chứng lên máy chủ.');
            }
        }
        statusEl.textContent = uploadedReturnImageUrls.length > 0 ? `Đã đính kèm ${uploadedReturnImageUrls.length}/3 ảnh` : '';
        input.value = '';
        renderReturnThumbnails();
    }

    function renderReturnThumbnails() {
        const wrap = document.getElementById('custReturnThumbsWrap');
        wrap.innerHTML = uploadedReturnImageUrls.map((url, idx) => `
            <div class="cust-return-thumb-item">
                <img src="${escapeHtml(url)}" alt="Minh chứng ${idx + 1}">
                <button type="button" class="cust-return-thumb-remove" onclick="removeReturnImage(${idx})" title="Xóa ảnh">&times;</button>
            </div>
        `).join('');
    }

    function removeReturnImage(idx) {
        uploadedReturnImageUrls.splice(idx, 1);
        document.getElementById('custReturnImgStatus').textContent =
            uploadedReturnImageUrls.length > 0 ? `Đã đính kèm ${uploadedReturnImageUrls.length}/3 ảnh` : '';
        renderReturnThumbnails();
    }

    function showReturnModalError(msg) {
        const alertEl = document.getElementById('custReturnAlert');
        alertEl.innerHTML = `<i class="fas fa-circle-exclamation"></i> <span>${escapeHtml(msg)}</span>`;
        alertEl.style.display = 'flex';
    }

    async function submitCustomerReturnOrder() {
        if (activeReturnOrderObj) {
            const elig = validateCustomerReturnEligibility(activeReturnOrderObj);
            if (!elig.allowed) {
                showReturnModalError(elig.message);
                return;
            }
        }

        const typeEl = document.querySelector('input[name="custReturnType"]:checked');
        const returnType = typeEl ? typeEl.value : 'REFUND';

        const reasonRadio = document.querySelector('input[name="custReturnReasonRadio"]:checked');
        if (!reasonRadio) {
            showReturnModalError('Vui lòng chọn lý do hoàn hàng!');
            return;
        }
        let finalReason = reasonRadio.value;
        if (finalReason === '__OTHER__') {
            const customVal = document.getElementById('custReturnCustomInput').value.trim();
            if (!customVal) {
                showReturnModalError('Vui lòng nhập lý do hoàn hàng chi tiết!');
                document.getElementById('custReturnCustomInput').focus();
                return;
            }
            finalReason = customVal;
        }

        const refundInfo = document.getElementById('custReturnRefundInput').value.trim();
        const payCode = activeReturnOrderObj && activeReturnOrderObj.paymentMethodCode ? activeReturnOrderObj.paymentMethodCode.toUpperCase() : 'COD';
        const paySt = activeReturnOrderObj && activeReturnOrderObj.paymentStatus ? activeReturnOrderObj.paymentStatus.toUpperCase() : '';
        const isOnlinePaid = payCode !== 'COD' && (paySt === 'PAID' || paySt === 'DA_THANH_TOAN');
        if (returnType === 'REFUND' && !isOnlinePaid && !refundInfo) {
            showReturnModalError('Vui lòng nhập thông tin tài khoản ngân hàng / ví MoMo để nhận tiền hoàn!');
            document.getElementById('custReturnRefundInput').focus();
            return;
        }

        const btn = document.getElementById('custReturnSubmitBtn');
        btn.disabled = true;
        btn.innerHTML = '<i class="fas fa-spinner fa-spin"></i> Đang gửi yêu cầu...';

        try {
            const res = await fetch('/api/orders/return', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({
                    orderCode: activeReturnOrderCode,
                    returnType: returnType,
                    reason: finalReason,
                    refundInfo: refundInfo,
                    evidenceImages: uploadedReturnImageUrls.join(',')
                })
            });
            const data = await res.json();
            if (data && data.success) {
                closeCustomerReturnOrderModal();
                if (typeof showToast === 'function') {
                    showToast('✅ ' + (data.message || 'Đã gửi yêu cầu hoàn hàng thành công!'));
                } else {
                    alert(data.message || 'Đã gửi yêu cầu hoàn hàng thành công!');
                }
                if (activeReturnOnSuccess) {
                    await activeReturnOnSuccess(data);
                }
            } else {
                showReturnModalError((data && data.message) || 'Không thể gửi yêu cầu hoàn hàng.');
                btn.disabled = false;
                btn.innerHTML = '<i class="fas fa-paper-plane"></i> Gửi yêu cầu hoàn hàng';
            }
        } catch (err) {
            console.error('Lỗi gửi yêu cầu hoàn hàng:', err);
            showReturnModalError('Không thể kết nối đến máy chủ. Vui lòng thử lại!');
            btn.disabled = false;
            btn.innerHTML = '<i class="fas fa-paper-plane"></i> Gửi yêu cầu hoàn hàng';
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

    window.validateCustomerReturnEligibility = validateCustomerReturnEligibility;
    window.openCustomerReturnOrderModal = openCustomerReturnOrderModal;
    window.closeCustomerReturnOrderModal = closeCustomerReturnOrderModal;
    window.onCustReturnTypeChange = onCustReturnTypeChange;
    window.onCustReturnReasonChange = onCustReturnReasonChange;
    window.handleReturnImagesSelect = handleReturnImagesSelect;
    window.removeReturnImage = removeReturnImage;
    window.submitCustomerReturnOrder = submitCustomerReturnOrder;
})();
