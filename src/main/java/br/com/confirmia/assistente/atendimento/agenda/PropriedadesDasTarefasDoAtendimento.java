package br.com.confirmia.assistente.atendimento.agenda;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** {@code assistente.atendimento.tarefas-de-fundo}: liga as tarefas de fundo do atendimento (os testes as desligam e chamam o laço direto). */
@ConfigurationProperties("assistente.atendimento")
record PropriedadesDasTarefasDoAtendimento(@DefaultValue("true") boolean tarefasDeFundo) {
}
