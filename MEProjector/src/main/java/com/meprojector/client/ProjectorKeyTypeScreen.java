package com.meprojector.client;

import com.meprojector.menu.ProjectorTerminalMenu;

import appeng.client.gui.implementations.KeyTypeSelectionScreen;
import appeng.core.AppEng;
import appeng.core.localization.GuiText;
import guideme.PageAnchor;

final class ProjectorKeyTypeScreen extends KeyTypeSelectionScreen<ProjectorTerminalMenu, ProjectorTerminalScreen> {

    ProjectorKeyTypeScreen(ProjectorTerminalScreen parent) {
        super(parent, parent.getMenu().getHost(), GuiText.ConfigureVisibleTypes.text());
    }

    @Override
    protected PageAnchor getHelpTopic() {
        // 投影仪没有 AE2 指南条目，复用合成终端的帮助锚点。
        return new PageAnchor(AppEng.makeId("items-blocks-machines/terminals.md"), "crafting-terminal-ui");
    }

    @Override
    public void onClose() {
        returnToParent();
    }
}
