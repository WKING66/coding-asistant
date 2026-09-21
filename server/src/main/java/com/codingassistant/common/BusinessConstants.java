package com.codingassistant.common;

/**
 * 跨业务模块共享的固定值。只收纳协议值、持久化状态和错误码，避免把普通文案也变成间接引用。
 */
public final class BusinessConstants {

    private BusinessConstants() {
    }

    public static final class ErrorCode {
        public static final int VALIDATION = 1001;
        public static final int USER_EXISTS = 1002;
        public static final int INVALID_CREDENTIALS = 1003;
        public static final int USER_DISABLED = 1004;
        public static final int VERIFICATION_CODE_INVALID = 1005;
        public static final int RATE_LIMITED = 1006;
        public static final int MAIL_UNAVAILABLE = 1007;
        public static final int UNAUTHORIZED = 1401;
        public static final int FORBIDDEN = 1403;
        public static final int USER_NOT_FOUND = 1404;
        /** 请求的接口路径不存在（通常是调用方写错了路径）。 */
        public static final int NOT_FOUND = 1405;
        public static final int INTERNAL_ERROR = 1500;
        public static final int PROVIDER_EXISTS = 2001;
        public static final int MODEL_EXISTS = 2002;
        public static final int PROVIDER_KEY_MISSING = 2003;
        public static final int MODEL_CONNECTION_FAILED = 2004;
        public static final int MODEL_NOT_FOUND = 2404;
        public static final int CONVERSATION_NOT_FOUND = 3404;
        public static final int CODE_INVALID = 4001;
        public static final int RUNNER_CONFIG_INVALID = 4002;
        public static final int EXECUTION_NOT_FOUND = 4404;
        public static final int RUNNER_UNAVAILABLE = 4502;

        private ErrorCode() {
        }
    }

    public static final class UserRole {
        public static final String USER = "USER";
        public static final String ADMIN = "ADMIN";

        private UserRole() {
        }
    }

    public static final class UserStatus {
        public static final String ACTIVE = "ACTIVE";
        public static final String DISABLED = "DISABLED";

        private UserStatus() {
        }
    }

    public static final class MessageRole {
        public static final String USER = "USER";
        public static final String ASSISTANT = "ASSISTANT";

        private MessageRole() {
        }
    }

    public static final class MessageStatus {
        public static final String GENERATING = "GENERATING";
        public static final String COMPLETED = "COMPLETED";
        public static final String FAILED = "FAILED";
        public static final String CANCELLED = "CANCELLED";

        private MessageStatus() {
        }
    }

    public static final class ExecutionStatus {
        public static final String RUNNING = "RUNNING";
        public static final String SUCCEEDED = "SUCCEEDED";
        public static final String FAILED = "FAILED";
        public static final String TIMED_OUT = "TIMED_OUT";

        private ExecutionStatus() {
        }
    }

    public static final class CodeLanguage {
        public static final String JAVA = "java";
        public static final String PYTHON = "python";
        public static final String PYTHON_ALIAS = "py";
        public static final String JAVASCRIPT = "javascript";
        public static final String JAVASCRIPT_ALIAS = "js";
        public static final String NODE_ALIAS = "node";

        private CodeLanguage() {
        }
    }

    public static final class ProviderType {
        public static final String OPENAI = "OPENAI";
        public static final String OPENAI_COMPATIBLE = "OPENAI_COMPATIBLE";
        public static final String OLLAMA = "OLLAMA";

        private ProviderType() {
        }
    }

    public static final class RedisKey {
        public static final String REGISTER_CODE = "auth:register:code:";
        public static final String REGISTER_COOLDOWN = "auth:register:cooldown:";
        public static final String REGISTER_ATTEMPTS = "auth:register:attempts:";
        public static final String REGISTER_IP = "auth:register:ip:";

        private RedisKey() {
        }
    }
}
