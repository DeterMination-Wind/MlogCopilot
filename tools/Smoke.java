import arc.*;
import arc.backend.sdl.*;
import arc.files.Fi;
import arc.util.ScreenUtils;
import arc.util.serialization.JsonReader;
import mindustry.*;
import mindustry.game.*;
import mindustry.content.Blocks;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.game.EventType.ClientLoadEvent;

import com.sun.net.httpserver.HttpServer;
import java.lang.reflect.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

/** Runs an isolated client with an entirely local fake model and real mod classloader. */
public class Smoke extends ClientLauncher{
    private static final String before = "set x 1\nend";
    private static final String after = "set x 2\nprint x\nprintflush message1\nwait 1\nend";
    private static volatile CountDownLatch allowTools = new CountDownLatch(1);
    private static final AtomicInteger requests = new AtomicInteger();
    private static HttpServer server;
    private int ticks = -1;
    private Object dialog, state;
    private mindustry.world.blocks.logic.LogicBlock.LogicBuild build;

    private static Object field(Object target, String name) throws Exception{
        Field f = target.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    private static void call(Object target, String method) throws Exception{
        Method m = target.getClass().getDeclaredMethod(method);
        m.setAccessible(true);
        m.invoke(target);
    }

    private static boolean chinese(){
        return Core.bundle != null && Core.bundle.getLocale().getLanguage().startsWith("zh");
    }

    private static String text(String zh, String en){
        return chinese() ? zh : en;
    }

    private static void shot(String name){
        ScreenUtils.saveScreenshot(new Fi(name + ".png"));
        System.out.println("SHOT " + name + " " + Core.graphics.getWidth() + " x " + Core.graphics.getHeight());
    }

    private static void serve() throws Exception{
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/chat/completions", exchange -> {
            try(exchange){
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                var json = new JsonReader().parse(body);
                int i = requests.incrementAndGet();
                if(i == 1) allowTools.await();
                if(i == 2 && !body.contains("message1")) throw new AssertionError("Missing player reply");
                if(json.get("tools").size < 18 || i > 2) throw new AssertionError("Tool workflow incomplete");
                String steps = chinese() ? "[\"检查跳转与输出\",\"确认信息板\",\"校验程序\"]" : "[\"Check jumps and outputs\",\"Confirm message board\",\"Validate program\"]";
                String question = text("要将结果输出到哪一块信息板？", "Which message board should receive the output?");
                String reply = i == 1 ? """
                    {"choices":[{"message":{"tool_calls":[
                      {"id":"plan","type":"function","function":{"name":"update_plan","arguments":{"steps":%s,"completed":1}}},
                      {"id":"ask","type":"function","function":{"name":"ask_user","arguments":{"question":"%s","options":["message1","message2"]}}}
                    ]},"finish_reason":"tool_calls"}]}
                    """.formatted(steps, question) : "{\"choices\":[{\"message\":{\"content\":\"" + after.replace("\n", "\\n") + "\"},\"finish_reason\":\"stop\"}]}";
                byte[] out = reply.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, out.length);
                exchange.getResponseBody().write(out);
            }catch(Throwable ex){
                ex.printStackTrace();
                System.exit(5);
            }
        });
        server.start();
    }

    public static void main(String[] args) throws Exception{
        Thread watchdog = new Thread(() -> {
            try{ Thread.sleep(90000); System.exit(4); }catch(Exception ignored){}
        });
        watchdog.setDaemon(true);
        watchdog.start();
        serve();
        SdlConfig config = new SdlConfig();
        config.width = 1240;
        config.height = 760;
        config.disableAudio = true;
        config.initialVisible = false;
        config.vSyncEnabled = false;
        Smoke smoke = new Smoke();
        Events.on(ClientLoadEvent.class, e -> smoke.ticks = 0);
        try{ new SdlApplication(smoke, config); }catch(Throwable e){ e.printStackTrace(); System.exit(2); }
        System.exit(0);
    }

    @Override public void update(){
        super.update();
        if(ticks < 0) return;
        try{
            ticks++;
            if(ticks == 45){
                for(var mod : Vars.mods.list()){
                    if(mod.main != null && mod.main.getClass().getName().startsWith("mlogcopilot.")) dialog = field(mod.main, "dialog");
                }
                if(dialog == null) throw new AssertionError("Mod did not initialize");
                System.out.println("LANG " + Core.bundle.getLocale() + " " + Core.bundle.get("mlogcopilot.task"));
                Core.settings.put("mlogcopilot.platform", "custom");
                Core.settings.put("mlogcopilot.provider", "compatible");
                Core.settings.put("mlogcopilot.model", "local-test");
                Core.settings.put("mlogcopilot.endpoint", "http://127.0.0.1:" + server.getAddress().getPort() + "/v1/chat/completions");
                Vars.ui.logic.show(before, null, false, code -> {});
            }
            if(ticks == 55){
                var launcher = (arc.scene.ui.layout.Table)Core.scene.find("mlogcopilot-editor");
                launcher.getChildren().first().fireClick();
                state = field(dialog, "state");
                Field f = state.getClass().getDeclaredField("prompt");
                f.setAccessible(true);
                f.set(state, text("让信息板每秒刷新一次 x 的值。", "Make the message board print the value of x once per second."));
                call(field(dialog, "view"), "rebuild");
            }
            if((ticks == 86 || ticks == 253 || ticks == 530 || ticks == 685) && Core.scene.getDialog() != null && Core.scene.getDialog().color.a < .99f){
                ticks--;
                return;
            }
            if(ticks == 125){
                shot("wide");
                Core.graphics.setWindowSize(390, 700);
            }
            if(ticks == 205){
                shot("phone");
                Core.scene.find("mlogcopilot-run").fireClick();
                ((arc.scene.ui.Dialog)field(dialog, "view")).hide();
            }
            if(ticks == 285){
                var launcher = (arc.scene.ui.layout.Table)Core.scene.find("mlogcopilot-editor");
                if(launcher == null) throw new AssertionError("Missing editor launcher");
                var icon = launcher.getChildren().first();
                var point = icon.localToStageCoordinates(new arc.math.geom.Vec2(20,20));
                System.out.println("LAUNCH " + launcher.getWidth() + " " + point);
                shot("hud");
                allowTools.countDown();
            }
            if(ticks == 323 && field(dialog, "question") == null && field(state, "handle") != null){
                ticks--;
                return;
            }
            if(ticks == 365){
                shot("ask");
                Object q = field(dialog, "question");
                if(q == null) throw new AssertionError("No question: " + field(state, "status") + " " + field(state, "log"));
                Core.scene.find("mlogcopilot-choice").fireClick();
                Core.graphics.setWindowSize(1180, 678);
            }
            if(ticks == 412 && field(state, "handle") != null){
                ticks--;
                return;
            }
            if(ticks == 460){
                if(!after.equals(field(state, "code")) || requests.get() != 2) throw new AssertionError("Failed agent: " + field(state, "status") + " " + field(state,"diagnostic"));
                if(Vars.ui.logic.canvas.save().contains("print")) throw new AssertionError("Changed before confirm");
                call(dialog, "reopen");
            }
            if(ticks == 545){
                shot("review");
                Core.scene.find("mlogcopilot-apply").fireClick();
                if(Vars.ui.logic.canvas.save().contains("print")) throw new AssertionError("Wrote before confirm");
                Core.scene.find("mlogcopilot-confirm").fireClick();
                if(!Vars.ui.logic.canvas.save().contains("print")) throw new AssertionError("Write failed");
                call(dialog, "undo");
                if(Vars.ui.logic.canvas.save().contains("print")) throw new AssertionError("Undo failed");
                Core.graphics.setWindowSize(680, 344);
            }
            if(ticks == 625){
                shot("short");
                dialog.getClass().getClassLoader().loadClass("mlogcopilot.ui.SettingsDialog").getMethod("show").invoke(null);
            }
            if(ticks == 705){
                shot("settings");
                Core.scene.getDialog().hide();
            }
            if(ticks == 750) ((arc.scene.ui.Dialog)field(dialog, "view")).hide();
            if(ticks == 820){
                Vars.ui.logic.hide();
                Core.graphics.setWindowSize(1120, 680);
            }
            if(ticks == 915){
                Vars.logic.reset();
                var map = Vars.maps.defaultMaps().find(Gamemode.survival::valid);
                if(map == null) throw new AssertionError("Missing bundled map");
                var rules = map.applyRules(Gamemode.sandbox);
                Vars.world.loadMap(map, rules);
                Vars.state.rules = rules;
                Vars.logic.play();
                Core.settings.put("tutorial", true);
                Core.settings.put("hints", false);
            }
            if(ticks == 1100){
                var core = Vars.state.rules.defaultTeam.core();
                int x = core.tileX() + 4, y = core.tileY() + 1;
                Vars.world.tile(x,y).setBlock(Blocks.microProcessor, core.team);
                Vars.world.tile(x+2,y+1).setBlock(Blocks.message, core.team);
                Vars.world.tile(x+2,y-1).setBlock(Blocks.message, core.team);
                build = (LogicBlock.LogicBuild)Vars.world.build(x,y);
                build.links.add(new LogicBlock.LogicLink(x+2,y+1,"message1",true));
                build.links.add(new LogicBlock.LogicLink(x+2,y-1,"message2",true));
                build.updateCode(before);
                Vars.control.input.config.showConfig(build);
                requests.set(0);
                allowTools = new CountDownLatch(1);
            }
            if(ticks == 1200){
                shot("world");
                Core.scene.find("mlogcopilot-config").fireClick();
                state = field(dialog, "state");
                Field f = state.getClass().getDeclaredField("prompt");
                f.setAccessible(true);
                f.set(state, text("让信息板每秒刷新一次 x 的值。", "Make the message board print the value of x once per second."));
                call(field(dialog, "view"), "rebuild");
            }
            if(ticks == 1300){
                Core.scene.find("mlogcopilot-run").fireClick();
                ((arc.scene.ui.Dialog)field(dialog, "view")).hide();
                Vars.control.input.config.hideConfig();
            }
            if(ticks == 1400){
                if(requests.get() == 0 && field(state, "handle") != null){ ticks--; return; }
                shot("live-hud");
                allowTools.countDown();
            }
            if(ticks == 1430 && field(dialog, "question") == null && field(state, "handle") != null){ ticks--; return; }
            if(ticks == 1500){
                shot("live-ask");
                Core.scene.find("mlogcopilot-choice").fireClick();
            }
            if(ticks == 1580){
                if(field(state, "handle") != null){ ticks--; return; }
                if(!before.equals(build.code)) throw new AssertionError("Processor changed before confirmation");
                call(dialog, "reopen");
            }
            if(ticks == 1660){
                shot("live-review");
                Core.scene.find("mlogcopilot-apply").fireClick();
                Core.scene.find("mlogcopilot-confirm").fireClick();
                if(!after.equals(build.code)) throw new AssertionError("Processor apply failed: " + build.code);
                call(dialog, "undo");
                if(!before.equals(build.code)) throw new AssertionError("Processor undo failed");
                System.out.println("SMOKE PASS");
                Core.app.exit();
            }
        }catch(Throwable e){ e.printStackTrace(); System.exit(3); }
    }
}
