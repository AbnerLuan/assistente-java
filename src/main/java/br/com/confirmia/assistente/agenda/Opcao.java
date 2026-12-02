package br.com.confirmia.assistente.agenda;

import java.time.Instant;
import java.util.List;

/** Um horário que o motor oferece: o início e o fim, os recursos escolhidos e o texto pronto ("quinta, 12/12, às 15:00, com Carla"), calculado no servidor (DA14). */
public record Opcao(Instant inicio, Instant fim, List<RecursoEscolhido> recursos, String texto) {
}
