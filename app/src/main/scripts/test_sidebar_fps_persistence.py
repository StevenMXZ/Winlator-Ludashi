#!/usr/bin/env python3
"""Run production sidebar persistence methods against a host metadata/widget fixture.

This checks save ordering and shortcut inheritance, not Android rendering or timing.
"""
import pathlib
import subprocess
import tempfile

root = pathlib.Path(__file__).resolve().parents[1] / 'java/com/winlator/cmod'
activity = (root / 'XServerDisplayActivity.java').read_text()
control = (root / 'ui/FpsLimiterControl.java').read_text()

def method(source, signature):
    start = source.index(signature)
    opening = source.index('{', start)
    depth = 1
    end = opening + 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]

fixture = r'''
import java.util.*;
public class SidebarFpsPersistenceTest {
    static class Container {
        Map<String,String> values = new HashMap<>();
        String getExtra(String key, String fallback) { return values.getOrDefault(key, fallback); }
        void putExtra(String key, String value) { if(value == null) values.remove(key); else values.put(key,value); }
        void setRendererFilterMode(int value) { putExtra("graphicsFilterMode",null); putExtra("rendererFilterMode",String.valueOf(value)); }
        void saveData() {}
    }
    static class Shortcut extends Container {
        Map<String,String> disk = new HashMap<>();
        void saveData() { disk = new HashMap<>(values); }
    }
    static class Switch { boolean isChecked() { return false; } void setChecked(boolean value) {} }
    static class Spinner { int getSelectedItemPosition() { return 0; } void setSelection(int value, boolean notify) {} }
    static class SeekBar {
        int progress;
        int getSelectedItemPosition() { return progress; }
        int getProgress() { return progress; }
        void setProgress(int value) { progress = value; }
        float getValue() { return 50f; }
    }
    static class Text { void setVisibility(int value) {} String value = ""; void setText(String s) { value = s; } String getText() { return value; } }
    static class R { static class id {
        static final int SWEnableFSR=1, SPUpscalerMode=2, SPPostFXMode=3, SPNativeFPS=4, SBSharpness=5;
    } }
    static class XServerRendererView { int limit; void setFpsLimit(int value) { limit=value; } }
    static class XServerDisplayActivity {
        boolean graphicsControlsReady=true;
        Container container=new Container(); Shortcut shortcut=new Shortcut();
        XServerRendererView renderer=new XServerRendererView();
        Map<Integer,Object> views=new HashMap<>();
        XServerDisplayActivity() {
            views.put(1,new Switch()); views.put(2,new Spinner()); views.put(3,new Spinner()); views.put(5,new SeekBar());
        }
        @SuppressWarnings("unchecked") <T> T findViewById(int id) { return (T)views.get(id); }
        Container getContainer() { return container; }
        XServerRendererView getXServerView() { return renderer; }
        ACTIVITY_METHODS
    }
    static class Control {
        static final String EXTRA_ENABLED="nativeFpsLimiterEnabled", EXTRA_LIMIT="nativeFpsLimit";
        static final int SLIDER_MAX_FPS=120, STEP_FPS=5, CUSTOM_POSITION=24;
        boolean initializing;
        int limit, selection;
        static final int VISIBLE=0,GONE=8;
        Spinner preset=new Spinner(); Switch pacing=new Switch();
        SeekBar slider=new SeekBar(); Text customValue=new Text();
        XServerDisplayActivity activity;
        Control(XServerDisplayActivity a) { activity=a; }
        XServerDisplayActivity findActivity() { return activity; }
        void choose(int value) {
            slider.setProgress(value >= SLIDER_MAX_FPS || (value > 0 && value % STEP_FPS != 0) ? CUSTOM_POSITION : value / STEP_FPS);
            customValue.setText(String.valueOf(value));
        }
        void updateLimitUi() {}
        CONTROL_METHODS
    }
    static void equal(Object expected, Object actual) {
        if(!Objects.equals(expected,actual)) throw new AssertionError(expected+" != "+actual);
    }
    public static void main(String[] args) {
        XServerDisplayActivity a=new XServerDisplayActivity();
        a.container.putExtra("nativeFpsLimit","60");
        Control fps=new Control(a);
        // Save a shortcut-only choice, then save unrelated graphics/exit state.
        fps.choose(45); fps.saveAndApply();
        a.saveSidebarGraphicsState();
        equal("45",a.shortcut.disk.get("nativeFpsLimit"));
        equal("0",a.shortcut.disk.get("rendererFilterMode"));
        equal(false,a.shortcut.disk.containsKey("graphicsFilterMode"));
        equal("60",a.container.getExtra("nativeFpsLimit",""));
        equal(false,a.shortcut.disk.containsKey("graphicsFpsPreset"));
        Control reopened=new Control(a);
        reopened.loadState(a.container,a.shortcut);
        equal(45,reopened.getChosenLimit());
        // Custom FPS, including disabling an inherited limit, survives autosave.
        fps.choose(73); fps.saveAndApply();
        a.saveSidebarGraphicsState(); equal("73",a.shortcut.disk.get("nativeFpsLimit"));
        fps.choose(0); fps.saveAndApply();
        a.saveSidebarGraphicsState(); equal("0",a.shortcut.disk.get("nativeFpsLimit"));
        // Untouched shortcuts must continue inheriting the container limit.
        a.shortcut=new Shortcut(); a.saveSidebarGraphicsState();
        Control inherited=new Control(a); inherited.loadState(a.container,a.shortcut);
        equal(60,inherited.getChosenLimit());
        // A real legacy spinner can still persist its preset.
        a.views.put(4,new Spinner()); a.saveSidebarGraphicsState();
        equal("0",a.shortcut.disk.get("graphicsFpsPreset"));
        // Turning FG off must override an enabled preset, even after graphics autosave.
        a.container.putExtra("frameGen","1"); a.shortcut.putExtra("frameGen","1");
        a.saveSidebarFrameGeneration(false); a.saveSidebarGraphicsState();
        equal("0",a.shortcut.disk.get("frameGen"));
        equal("1",a.container.getExtra("frameGen",""));
        a.saveSidebarFrameGeneration(true);
        equal("1",a.shortcut.disk.get("frameGen"));
        // Game-specific FG settings cannot leak into the container or other games.
        a.container.putExtra("frameGenMultiplier", "2");
        a.container.putExtra("frameGenTargetRate", "-1");
        a.container.putExtra("frameGenFlowScale", "70");
        a.saveSidebarFrameGenerationSettings(3, 90, 50);
        equal("3",a.shortcut.disk.get("frameGenMultiplier"));
        equal("90",a.shortcut.disk.get("frameGenTargetRate"));
        equal("50",a.shortcut.disk.get("frameGenFlowScale"));
        equal("2",a.container.getExtra("frameGenMultiplier",""));
        equal("-1",a.container.getExtra("frameGenTargetRate",""));
        equal("70",a.container.getExtra("frameGenFlowScale",""));
        a.saveSidebarFrameGeneration(false); a.saveSidebarGraphicsState();
        equal("3",a.shortcut.disk.get("frameGenMultiplier"));
        equal("90",a.shortcut.disk.get("frameGenTargetRate"));
        equal("50",a.shortcut.disk.get("frameGenFlowScale"));
        Shortcut firstGame=a.shortcut;
        a.shortcut=new Shortcut();
        a.saveSidebarFrameGenerationSettings(4, 144, 100);
        equal("4",a.shortcut.disk.get("frameGenMultiplier"));
        equal("144",a.shortcut.disk.get("frameGenTargetRate"));
        equal("100",a.shortcut.disk.get("frameGenFlowScale"));
        equal("3",firstGame.disk.get("frameGenMultiplier"));
        equal("90",firstGame.disk.get("frameGenTargetRate"));
        equal("50",firstGame.disk.get("frameGenFlowScale"));
        // Container sessions still use the same persistence path.
        a.shortcut=null; fps.choose(30); fps.saveAndApply();
        equal("30",a.container.getExtra("nativeFpsLimit",""));
        a.saveSidebarFrameGeneration(false);
        equal("0",a.container.getExtra("frameGen",""));
        a.saveSidebarFrameGenerationSettings(4, 120, 40);
        equal("4",a.container.getExtra("frameGenMultiplier",""));
        equal("120",a.container.getExtra("frameGenTargetRate",""));
        equal("40",a.container.getExtra("frameGenFlowScale",""));
        System.out.println("PASS: FPS and FG settings, independent shortcuts and container sessions");
    }
}
'''
limit_settings = (root / 'widget/FpsLimitSettings.java').read_text()
limit_settings = '\n'.join(line for line in limit_settings.splitlines()
    if not line.startswith(('package ', 'import ')))
limit_settings = limit_settings.replace('public final class FpsLimitSettings', 'static final class FpsLimitSettings')
fixture = fixture.replace('    static class Control {', limit_settings + '\n    static class Control {')
fixture = fixture.replace('ACTIVITY_METHODS', '\n'.join(method(activity, s) for s in [
    'private void saveSidebarGraphicsState()', 'private void saveSidebarFrameGeneration(', 'private void saveSidebarFrameGenerationSettings(', 'public Shortcut getShortcut()']))
fixture = fixture.replace('CONTROL_METHODS', '\n'.join(method(control, s) for s in [
    'private void loadState(', 'private void saveAndApply()', 'private int getChosenLimit()', 'private int parsePositiveOrZero(']))
with tempfile.TemporaryDirectory(prefix='ludashi-fps-') as folder:
    path = pathlib.Path(folder)
    java = path / 'SidebarFpsPersistenceTest.java'
    java.write_text(fixture)
    subprocess.run(['java', '-m', 'jdk.compiler/com.sun.tools.javac.Main', str(java)], check=True)
    subprocess.run(['java', '-cp', folder, 'SidebarFpsPersistenceTest'], check=True)
