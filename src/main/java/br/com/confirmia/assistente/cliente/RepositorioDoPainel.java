package br.com.confirmia.assistente.cliente;

import java.sql.Types;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Optional;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.texto.SecoesDaBase;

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

	/** Algum número do cliente tem "Serviços e preços" na base (spec I, I4, D7): sem isso a IA não responde. */
	boolean baseComServicos() {
		return jdbc.sql("SELECT ia_base FROM atendimento_config WHERE ia_base IS NOT NULL").query(String.class).list().stream()
				.anyMatch(SecoesDaBase::temServicos);
	}

	/** O responsável dispensou o cartão dos primeiros passos. */
	boolean primeirosPassosDispensados() {
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM painel_do_cliente WHERE primeiros_passos_dispensados_em IS NOT NULL)").query(Boolean.class).single();
	}

	/** Grava a primeira revisão das instruções; as seguintes não mudam o instante (a linha é do cliente do contexto,). */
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

	/** O tema que vale quando o cliente nunca escolheu (spec T, D2): o mesmo padrão da coluna. */
	static final String TEMA_PADRAO = "deu-retorno";

	/** O nome de exibição, se há logo (D15) e o tema do painel (spec T); sem a linha do cliente, nada e o tema padrão. */
	record Identidade(@Nullable String nomeExibicao, boolean temLogo, String tema) {
	}

	/** O logo gravado: os bytes, o tipo e o hash (o ETag). */
	static final class Logo {

		private final byte[] bytes;

		private final String tipo;

		private final String sha256;

		Logo(byte[] bytes, String tipo, String sha256) {
			this.bytes = bytes;
			this.tipo = tipo;
			this.sha256 = sha256;
		}

		byte[] bytes() {
			return bytes;
		}

		String tipo() {
			return tipo;
		}

		String sha256() {
			return sha256;
		}

	}

	Identidade identidade() {
		return jdbc.sql("SELECT nome_exibicao, logo IS NOT NULL AS tem_logo, tema FROM painel_do_cliente")
				.query((rs, i) -> new Identidade(rs.getString("nome_exibicao"), rs.getBoolean("tem_logo"), rs.getString("tema"))).optional()
				.orElse(new Identidade(null, false, TEMA_PADRAO));
	}

	/** Só o tema do cliente do contexto (spec T2: a paleta da equipe é a da instalação); sem a linha, o padrão. */
	String tema() {
		return identidade().tema();
	}

	/** O logo do cliente do contexto (o RLS filtra: nunca o de outro cliente). */
	Optional<Logo> logo() {
		return jdbc.sql("SELECT logo, logo_tipo, logo_sha256 FROM painel_do_cliente WHERE logo IS NOT NULL")
				.query((rs, i) -> new Logo(rs.getBytes("logo"), rs.getString("logo_tipo"), rs.getString("logo_sha256"))).optional();
	}

	/** Grava só o nome de exibição (o logo fica como está) e, se vier, o tema ({@code null} mantém o que está). */
	void gravarNomeDeExibicao(@Nullable String nome, @Nullable String tema) {
		var agora = OffsetDateTime.now(relogio);
		jdbc.sql("INSERT INTO painel_do_cliente (nome_exibicao, tema, atualizado_em) VALUES (?, COALESCE(?, '" + TEMA_PADRAO
				+ "'), ?) ON CONFLICT ON CONSTRAINT painel_do_cliente_pkey DO UPDATE SET "
				+ "nome_exibicao = EXCLUDED.nome_exibicao, tema = COALESCE(?, painel_do_cliente.tema), atualizado_em = EXCLUDED.atualizado_em")
				.param(1, nome, Types.VARCHAR)
				.param(2, tema, Types.VARCHAR).param(3, agora).param(4, tema, Types.VARCHAR).update();
	}

	/** Grava só o tema do painel (o nome e o logo ficam como estão). */
	void gravarTema(String tema) {
		var agora = OffsetDateTime.now(relogio);
		jdbc.sql("INSERT INTO painel_do_cliente (tema, atualizado_em) VALUES (?, ?) ON CONFLICT ON CONSTRAINT painel_do_cliente_pkey DO UPDATE SET "
				+ "tema = EXCLUDED.tema, atualizado_em = EXCLUDED.atualizado_em").params(tema, agora).update();
	}

	/** Grava o nome e troca o logo (novo) ou o tira ({@code logo} nulo); o tema só muda se vier ({@code null} mantém). */
	void gravarIdentidade(@Nullable String nome, @Nullable Logo logo, @Nullable String tema) {
		var agora = OffsetDateTime.now(relogio);
		if (logo == null) {
			jdbc.sql("INSERT INTO painel_do_cliente (nome_exibicao, tema, atualizado_em) VALUES (?, COALESCE(?, '" + TEMA_PADRAO
					+ "'), ?) ON CONFLICT ON CONSTRAINT painel_do_cliente_pkey DO UPDATE SET "
					+ "nome_exibicao = EXCLUDED.nome_exibicao, logo = NULL, logo_tipo = NULL, logo_sha256 = NULL, tema = COALESCE(?, painel_do_cliente.tema), "
					+ "atualizado_em = EXCLUDED.atualizado_em").param(1, nome, Types.VARCHAR).param(2, tema, Types.VARCHAR).param(3, agora)
					.param(4, tema, Types.VARCHAR).update();
			return;
		}
		jdbc.sql("INSERT INTO painel_do_cliente (nome_exibicao, logo, logo_tipo, logo_sha256, tema, atualizado_em) VALUES (?, ?, ?, ?, COALESCE(?, '"
				+ TEMA_PADRAO + "'), ?) "
				+ "ON CONFLICT ON CONSTRAINT painel_do_cliente_pkey DO UPDATE SET nome_exibicao = EXCLUDED.nome_exibicao, logo = EXCLUDED.logo, "
				+ "logo_tipo = EXCLUDED.logo_tipo, logo_sha256 = EXCLUDED.logo_sha256, tema = COALESCE(?, painel_do_cliente.tema), atualizado_em = EXCLUDED.atualizado_em")
				.param(1, nome, Types.VARCHAR).param(2, logo.bytes(), Types.BINARY).param(3, logo.tipo()).param(4, logo.sha256()).param(5, tema, Types.VARCHAR)
				.param(6, agora)
				.param(7, tema, Types.VARCHAR).update();
	}

	/** As respostas da IA enviadas no intervalo [inicio, fim): envios gravados cuja mensagem é do papel assistant (o mesmo critério da conversa de teste). */
	int respostasDaIa(String inicio, String fim) {
		return jdbc.sql("SELECT count(*) FROM mensagem_enviada e JOIN mensagem m ON m.conversa_id = e.conversa_id AND m.wa_msg_id = e.wa_msg_id "
				+ "WHERE m.papel = 'assistant' AND e.enviada_em >= ? AND e.enviada_em < ?").params(inicio, fim).query(Integer.class).single();
	}

	/** O maior limiar (80 ou 100) do aviso de custo de IA do período; 0 se nenhum foi gravado. */
	int limiarDoAvisoDeCusto(String periodo) {
		return jdbc.sql("SELECT coalesce(max(limiar), 0) FROM aviso_de_limite WHERE tipo = 'custo_ia_mes' AND periodo = ?").param(periodo)
				.query(Integer.class).single();
	}
}
