package br.com.confirmia.assistente.atendimento.retomada;

/** Uma tentativa da retomada (D3): {@code aposDias} dias depois da última mensagem da clínica, com o texto fixo. */
public record TentativaDaRetomada(int aposDias, String texto) {
}
