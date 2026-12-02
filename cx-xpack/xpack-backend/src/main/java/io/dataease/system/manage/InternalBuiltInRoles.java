package io.dataease.system.manage;

public final class InternalBuiltInRoles {
    public static final long ADMINISTRATOR = 1L;
    public static final long ANALYST = 2L;
    public static final long MEMBER = 3L;

    private InternalBuiltInRoles() {
    }

    public static boolean contains(Long id) {
        return id != null && (id == ADMINISTRATOR || id == ANALYST || id == MEMBER);
    }
}
