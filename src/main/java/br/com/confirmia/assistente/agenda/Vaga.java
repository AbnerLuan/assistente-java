package br.com.confirmia.assistente.agenda;

import java.time.Instant;
import java.util.List;

/** Um horário que abriu (AG6, DG6.2): o período e os recursos que ficaram livres, e por quê ({@code cancelado}, {@code remarcado}, {@code expirado} ou {@code bloqueio_removido}). */
public record Vaga(long id, long agendaId, List<Long> recursoIds, Instant inicio, Instant fim, String motivo) {
}
