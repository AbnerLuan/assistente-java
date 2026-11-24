package br.com.confirmia.assistente.auditoria;

import java.util.List;

import org.jspecify.annotations.Nullable;

/** Uma página do leitor: as mais novas primeiro; {@code proximo} é o id da última quando a página veio cheia. */
public record PaginaDeAuditoria(List<ItemDeAuditoria> itens, @Nullable Long proximo) {
}
