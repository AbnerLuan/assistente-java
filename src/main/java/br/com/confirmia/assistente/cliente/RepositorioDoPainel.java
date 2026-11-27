package br.com.confirmia.assistente.cliente;

import java.time.Clock;
import java.time.OffsetDateTime;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/** O banco do painel do cliente (spec P): o nome do cliente do pedido, os fatos dos primeiros passos e a linha {@code painel_do_cliente}. O RLS filtra as tabelas de negócio. */
@Component
@NoPerfilAtendimento
class RepositorioDoPainel {

	private final JdbcClient jdbc;
	private final Clock relogio;

	RepositorioDoPainel(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** O nome do cliente em que o pedido corre ({@code cliente} é global, lida pela chave dele). */
	String nomeDoCliente() {
		long id = ContextoDoCliente.exigir().valor();
		return jdbc.sql("SELECT nome FROM cliente WHERE id = ?").param(id).query(String.class).optional().orElse("");
	}

	/** Algum número do cliente, ativo, está conectado na Evolution (a coluna que a verificação periódica mantém)? */
	boolean temNumeroConectado() {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM numero WHERE ativo AND status = 'conectado')").query(Boolean.class).single();
	}

	/** As instruções da IA já foram revisadas (D14): a pessoa salvou Configurar a IA ou tocou "revisei" ({@code painel_do_cliente}, uma linha por cliente). */
	boolean instrucoesRevisadas() {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM painel_do_cliente WHERE instrucoes_revisadas_em IS NOT NULL)").query(Boolean.class).single();
	}

	/** O responsável dispensou o cartão dos primeiros passos. */
	boolean primeirosPassosDispensados() {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM painel_do_cliente WHERE primeiros_passos_dispensados_em IS NOT NULL)").query(Boolean.class).single();
	}

	/** Grava a primeira revisão das instruções; as seguintes não mudam o instante (a linha é do cliente do contexto, o RLS conferido por {@code tenant_id}). */
	void marcarInstrucoesRevisadas() {
		var agora = OffsetDateTime.now(relogio);
		jdbc.sql(
				"INSERT INTO painel_do_cliente (instrucoes_revisadas_em, atualizado_em) VALUES (?, ?) ON CONFLICT ON CONSTRAINT painel_do_cliente_pkey DO UPDATE SET "
						+ "instrucoes_revisadas_em = COALESCE(painel_do_cliente.instrucoes_revisadas_em, EXCLUDED.instrucoes_revisadas_em), atualizado_em = EXCLUDED.atualizado_em")
				.params(agora, agora).update();
	}

	/** Grava o primeiro "dispensar" dos primeiros passos. */
	void dispensarPrimeirosPassos() {
		var agora = OffsetDateTime.now(relogio);
		jdbc.sql(
				"INSERT INTO painel_do_cliente (primeiros_passos_dispensados_em, atualizado_em) VALUES (?, ?) ON CONFLICT ON CONSTRAINT painel_do_cliente_pkey DO UPDATE SET "
						+ "primeiros_passos_dispensados_em = COALESCE(painel_do_cliente.primeiros_passos_dispensados_em, EXCLUDED.primeiros_passos_dispensados_em), "
						+ "atualizado_em = EXCLUDED.atualizado_em")
				.params(agora, agora).update();
	}

	/** A IA já respondeu alguma conversa (a conversa de teste): um envio gravado cuja mensagem é do papel assistant, não qualquer envio. */
	boolean temEnvioDaIa() {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM mensagem_enviada e JOIN mensagem m ON m.conversa_id = e.conversa_id AND m.wa_msg_id = e.wa_msg_id "
				+ "WHERE m.papel = 'assistant')").query(Boolean.class).single();
	}
}
