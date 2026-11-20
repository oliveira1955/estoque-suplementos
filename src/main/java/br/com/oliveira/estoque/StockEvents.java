package br.com.oliveira.estoque;

import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Component
@EnableScheduling
class StockEvents {
 private final CopyOnWriteArrayList<SseEmitter> clients = new CopyOnWriteArrayList<>();
 SseEmitter subscribe() {
  var emitter = new SseEmitter(25 * 60 * 1000L);
  clients.add(emitter);
  emitter.onCompletion(() -> clients.remove(emitter));
  emitter.onTimeout(() -> { clients.remove(emitter); emitter.complete(); });
  emitter.onError(e -> clients.remove(emitter));
  try { emitter.send(SseEmitter.event().name("ready").data("connected")); }
  catch (Exception e) { clients.remove(emitter); }
  return emitter;
 }
 void afterCommit() {
  TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
   @Override public void afterCommit() { broadcast("stock"); }
  });
 }
 @Scheduled(fixedDelay=20000) void heartbeat() { broadcast("heartbeat"); }
 private void broadcast(String event) {
  for (var client : clients) {
   try { client.send(SseEmitter.event().name(event).data("refresh")); }
   catch (Exception e) { clients.remove(client); client.complete(); }
  }
 }
}
