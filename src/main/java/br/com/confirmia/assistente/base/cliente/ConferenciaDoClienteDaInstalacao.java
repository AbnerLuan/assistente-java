package br.com.confirmia.assistente.base.cliente;

import java.util.List;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Na subida (antes dos laços de fundo), confere que o cliente da instalação existe e está ativo (spec F2, CAF2.14): sem isso o RLS devolveria
 * tudo vazio em silêncio. Lê no próprio cliente (a política do {@code cliente} é por {@code id}).
 */
@Component
final class ConferenciaDoClienteDaInstalacao implements SmartInitializingSingleton {

	private final JdbcClient jdbc;
	private final ClienteDaInstalacao instalacao;

	ConferenciaDoClienteDaInstalacao(JdbcClient jdbc, ClienteDaInstalacao instalacao) {
		this.jdbc = jdbc;
		this.instalacao = instalacao;
	}

	@Override
	public void afterSingletonsInstantiated() {
		conferir();
	}

	void conferir() {
		IdDoCliente id = instalacao.id();
		List<String> situacao = ContextoDoCliente.executar(id,
				() -> jdbc.sql("SELECT situacao FROM cliente WHERE id = ?").param(id.valor()).query(String.class).list());
		if (situacao.isEmpty()) {
			throw new IllegalStateException(ClienteDaInstalacao.CHAVE + " aponta para o cliente " + id + ", que não existe");
		}
		if (!"ativo".equals(situacao.getFirst())) {
			throw new IllegalStateException(
					ClienteDaInstalacao.CHAVE + " aponta para o cliente " + id + ", que está " + situacao.getFirst() + " (precisa estar ativo)");
		}
	}
}
