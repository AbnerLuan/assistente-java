package br.com.confirmia.assistente.cliente;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/** As leituras do painel do cliente (spec P): o nome do cliente do pedido e os fatos dos primeiros passos. O RLS filtra as tabelas de negócio. Só lê. */
@Component
@NoPerfilAtendimento
class RepositorioDoPainel {

	private final JdbcClient jdbc;

	RepositorioDoPainel(JdbcClient jdbc) {
		this.jdbc = jdbc;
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

	/** Alguma configuração de número do cliente já tem instruções da IA escritas (alguma coisa além de espaço, quebra de linha e tabulação)? */
	boolean temInstrucoes() {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM atendimento_config WHERE ia_instrucoes ~ '\\S')")
				.query(Boolean.class).single();
	}

	/** A IA já respondeu alguma conversa (a conversa de teste): um envio gravado cuja mensagem é do papel assistant, não qualquer envio. */
	boolean temEnvioDaIa() {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM mensagem_enviada e JOIN mensagem m ON m.conversa_id = e.conversa_id AND m.wa_msg_id = e.wa_msg_id "
				+ "WHERE m.papel = 'assistant')").query(Boolean.class).single();
	}
}
