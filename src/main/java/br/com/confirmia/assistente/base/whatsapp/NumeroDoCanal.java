package br.com.confirmia.assistente.base.whatsapp;

/** O que o canal precisa saber do número (a linha de numero lida pelo chamador). */
public record NumeroDoCanal(long id, String instancia, String telefone, String botLid, boolean ativo, String status) {
}
