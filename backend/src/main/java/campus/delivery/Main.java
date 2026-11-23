package campus.delivery;

import java.nio.file.Path;
import java.time.Clock;
import java.util.concurrent.CountDownLatch;

/** 校园点餐配送服务的启动入口. */
public final class Main {
  private Main() {}

  /**
   * 启动本地服务，等待桌面窗口关闭或进程退出.
   *
   * @param arguments 可选的监听端口、数据库路径和 {@code --desktop} 标志
   * @throws Exception 初始化或运行服务失败，或等待期间线程被中断
   */
  public static void main(String[] arguments) throws Exception {
    int port = arguments.length > 0 ? Integer.parseInt(arguments[0]) : 8780;
    Path data = Path.of(arguments.length > 1 ? arguments[1] : "data/campus.db");
    var application = new DeliveryApplication(new Database(data), Clock.systemUTC());
    var stop = new CountDownLatch(1);
    try (Server server = new Server(port, application)) {
      Runtime.getRuntime().addShutdownHook(new Thread(stop::countDown, "delivery-shutdown"));
      server.start();
      System.out.println("Campus Delivery: http://127.0.0.1:" + server.port());
      System.out.println("SQLite: " + data.toAbsolutePath().normalize());
      if (arguments.length > 2 && arguments[2].equals("--desktop")) {
        // The desktop launcher closes this pipe when its window exits.
        System.in.read();
      } else {
        stop.await();
      }
    }
  }
}
