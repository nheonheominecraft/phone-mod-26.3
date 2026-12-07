package dev.phonemod.phone.ui;

import dev.phonemod.phone.Phone;
import dev.phonemod.phone.PhoneMod;
import dev.phonemod.phone.api.App;
import dev.phonemod.phone.media.ViewCapture;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/** Open while you're using the phone: gives you a cursor and keyboard. The world keeps going behind it. */
public final class PhoneScreen extends Screen {
    private double pressX, pressY;
    private boolean pressOnBar, dragged;

    public PhoneScreen() {
        super(Component.literal("Phone"));
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // no dimming or blur: you look at the phone over the world
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        ViewCapture.frame();
        PhoneRenderer.render(g, width, height, mouseX, mouseY, true, partialTick);
    }

    @Override
    public void removed() {
        Phone.get().unfocused();
    }

    @Override
    public void onClose() {
        Phone.get().unfocused();
        super.onClose();
    }

    private App app() { return Phone.get().current(); }

    @Override
    public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
        double px = PhoneRenderer.toPhoneX(e.x()), py = PhoneRenderer.toPhoneY(e.y());
        pressX = px;
        pressY = py;
        dragged = false;
        if (!PhoneRenderer.overPhone(e.x(), e.y())) {
            onClose();
            return true;
        }
        if (e.button() == 1) { Phone.get().back(); return true; }
        if (e.button() == 3) { Phone.get().back(); return true; }
        Phone.Banner b = PhoneRenderer.bannerAt(px, py);
        if (b != null) {
            Phone.get().dismissBanner(b);
            if (b.onClick != null) b.onClick.run();
            return true;
        }
        pressOnBar = py >= G.H - 14 && px > G.W / 2f - 50 && px < G.W / 2f + 50;
        if (pressOnBar) return true;
        app().mouseClicked(px, py, e.button());
        return true;
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
        double px = PhoneRenderer.toPhoneX(e.x()), py = PhoneRenderer.toPhoneY(e.y());
        if (Math.abs(px - pressX) + Math.abs(py - pressY) > 4) dragged = true;
        if (pressOnBar) return true;
        app().mouseDragged(px, py, dx / PhoneRenderer.lastScale, dy / PhoneRenderer.lastScale);
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent e) {
        double px = PhoneRenderer.toPhoneX(e.x()), py = PhoneRenderer.toPhoneY(e.y());
        if (pressOnBar) {
            pressOnBar = false;
            // tap or swipe up on the home bar: go home (unlocks too)
            if (!dragged || py < pressY - 20) homeGesture();
            return true;
        }
        app().mouseReleased(px, py, e.button());
        return true;
    }

    private void homeGesture() {
        Phone p = Phone.get();
        if (p.locked()) p.unlock();
        else p.goHome();
    }

    @Override
    public boolean mouseScrolled(double x, double y, double scrollX, double scrollY) {
        app().mouseScrolled(PhoneRenderer.toPhoneX(x), PhoneRenderer.toPhoneY(y), scrollY);
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent e) {
        int key = e.key();
        App app = app();
        if (app.typing()) {
            if (app.keyPressed(key, e.modifiers())) return true;
            if (key == GLFW.GLFW_KEY_ESCAPE) { onClose(); return true; }
            return true;
        }
        if (app.keyPressed(key, e.modifiers())) return true;
        if (key == GLFW.GLFW_KEY_ESCAPE) { onClose(); return true; }
        if (key == GLFW.GLFW_KEY_BACKSPACE) { Phone.get().back(); return true; }
        if (key == GLFW.GLFW_KEY_HOME || key == GLFW.GLFW_KEY_H) { homeGesture(); return true; }
        if (PhoneMod.PHONE_KEY.matches(e)) {
            Phone.get().putAway();
            return true;
        }
        if (PhoneMod.USE_KEY.matches(e)) { onClose(); return true; }
        return true;
    }

    @Override
    public boolean charTyped(CharacterEvent e) {
        int cp = e.codepoint();
        if (Character.isBmpCodePoint(cp)) app().charTyped((char) cp);
        return true;
    }
}
