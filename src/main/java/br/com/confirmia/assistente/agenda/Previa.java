package br.com.confirmia.assistente.agenda;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/** A prévia de uma marcação ou de uma mudança de horário (DAG3.4): o fim, os recursos que ela usaria, o que conflita e os avisos. Nada é gravado. */
public record Previa(Instant fim, List<RecursoEscolhido> recursos, List<Conflito> conflitos, Set<Aviso> avisos) {
}
