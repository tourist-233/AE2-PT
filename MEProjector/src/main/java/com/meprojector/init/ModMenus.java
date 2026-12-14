package com.meprojector.init;

import java.util.Objects;

import com.meprojector.menu.ProjectorTerminalMenu;

public final class ModMenus {

    /** 强制类初始化，使菜单类型在 AE2 的注册事件之前入队。 */
    public static void init() {
        Objects.requireNonNull(ProjectorTerminalMenu.TYPE);
    }

    private ModMenus() {
    }
}
