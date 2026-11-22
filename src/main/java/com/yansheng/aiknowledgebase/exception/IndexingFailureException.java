package com.yansheng.aiknowledgebase.exception;
public class IndexingFailureException extends IllegalStateException {
    public IndexingFailureException(String message) { super(message); }
    public IndexingFailureException(String message, Throwable cause) { super(message,cause); }
}
