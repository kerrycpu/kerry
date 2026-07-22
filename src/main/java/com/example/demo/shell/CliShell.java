package com.example.demo.shell;

import com.example.demo.ilink.IlinkService;
import com.example.demo.service.weather.WeatherService;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.util.Scanner;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 应用启动后在后台运行的交互式命令行 Shell。
 *
 * <p>从标准输入读取命令，支持天气查询、iLink 联通测试等调试操作，不影响 Web 服务正常运行。</p>
 */
@Component
@RequiredArgsConstructor
public class CliShell {

    private static final String VERSION = "v1.0.0";
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private volatile boolean running = true;

    private final WeatherService weatherService;
    private final IlinkService ilinkService;

    /**
     * 应用就绪后启动 CLI 读取循环。
     *
     * <p>在独立线程中阻塞读取 {@code System.in}，直到用户输入 {@code exit} 或应用关闭。</p>
     */
    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        executor.submit(() -> {
            Scanner scanner = new Scanner(System.in);
            System.out.println("输入命令 (help 查看帮助, exit 退出)");

            while (running) {
                System.out.print("> ");
                String input = scanner.nextLine().trim();
                System.out.println(execute(input));
            }
        });
    }

    /** CLI 输入 → 此方法：split 命令和参数 → switch 分发 */
    private String execute(String input) {
        String[] parts = input.split(" ", 2);
        String command = parts[0];
        String args = parts.length > 1 ? parts[1] : "";

        return switch (command) {
            case "help" -> """
                    help       - 显示帮助信息
                    version    - 显示版本
                    status     - 显示程序状态
                    weather    - 查询天气 (例: weather 北京)
                    testilink  - 测试 ilink 联通
                    exit       - 退出程序""";
            case "version" -> VERSION;
            case "status"  -> "程序运行中...";
            case "weather" -> weatherService.getWeather(args);
            case "testilink" -> ilinkService.testConnection();
            case "exit"    -> { running = false; yield "已退出"; }
            default        -> "未知命令: " + command;
        };
    }

    /**
     * 应用关闭时停止 CLI 线程池。
     */
    @PreDestroy
    public void stop() {
        running = false;
        executor.shutdownNow();
    }

}
