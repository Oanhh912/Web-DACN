package com.bookstore.model;

import java.io.Serializable;

/**
 * Model đại diện cho một thông báo nghiệp vụ gửi đến Admin
 */
public class AdminNotification implements Serializable {
    private static final long serialVersionUID = 1L;

    private int id;
    private String title;
    private String message;
    private String type; // ORDER_NEW, ORDER_CANCEL, REVIEW_NEW, CONTACT_NEW, STOCK_LOW, STOCK_OUT
    private String referenceId;
    private String link;
    private boolean isRead;
    private String createdAt;

    public AdminNotification() {
    }

    public AdminNotification(int id, String title, String message, String type, String referenceId, String link, boolean isRead, String createdAt) {
        this.id = id;
        this.title = title;
        this.message = message;
        this.type = type;
        this.referenceId = referenceId;
        this.link = link;
        this.isRead = isRead;
        this.createdAt = createdAt;
    }

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getReferenceId() {
        return referenceId;
    }

    public void setReferenceId(String referenceId) {
        this.referenceId = referenceId;
    }

    public String getLink() {
        return link;
    }

    public void setLink(String link) {
        this.link = link;
    }

    public boolean isRead() {
        return isRead;
    }

    public void setRead(boolean read) {
        isRead = read;
    }

    public String getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(String createdAt) {
        this.createdAt = createdAt;
    }
}
