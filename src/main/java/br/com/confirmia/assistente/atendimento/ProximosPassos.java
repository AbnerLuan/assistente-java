package br.com.confirmia.assistente.atendimento;

import java.time.Clock;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O resumo do pré-agendamento no banco (spec "Atendimento que vende", fatia VP, D13). Tudo roda no cliente do contexto (o RLS filtra) e por conversa.
 * A chave única {@code (conversa, wa_msg_id)}, com o {@code wa_msg_id} da última mensagem do contato no pedido, faz do mesmo pedido reprocessado um
 * no-op: nenhuma segunda linha e nenhum segundo aviso (garantia 6). Só nome, procedimento e preferência de horário (D12.2).
 */
@Component
@NoPerfilAtendimento
public class ProximosPassos {

	/** O resumo gravado, como o aviso à equipe o lê. */
	public record Resumo(String nome, String procedimento, String preferenciaHorario) {
	}

	/** Os números do Início (P D7): quantos pré-agendamentos e quantos marcados o cliente tem. */
	public record Contagem(long preAgendados, long marcados) {
	}

	private final JdbcClient jdbc;
	private final Clock relogio;

	ProximosPassos(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/**
	 * Grava o pré-agendamento da conversa. {@code ultimaMensagemId} é a última mensagem do contato que o pedido viu; o {@code wa_msg_id} dela é a chave
	 * (sem {@code wa_msg_id}, a própria mensagem; sem mensagem, o pedido). True se gravou agora, false se a conversa já tinha este pré-agendamento.
	 */
	boolean gravar(long conversaId, long numeroId, @Nullable Long ultimaMensagemId, long pedidoDbId, ProximoPasso resumo) {
		return gravarComId(conversaId, numeroId, ultimaMensagemId, pedidoDbId, resumo) != null;
	}

	/** A mesma, devolvendo o id da linha criada (a referência que o evento da transferência guarda); nulo se já havia. */
	@Nullable
	Long gravarComId(long conversaId, long numeroId, @Nullable Long ultimaMensagemId, long pedidoDbId, ProximoPasso resumo) {
		String chave = chave(conversaId, ultimaMensagemId, pedidoDbId);
		String agora = Tempo.agora(relogio);
		return jdbc.sql("INSERT INTO proximo_passo (conversa_id, numero_id, wa_msg_id, nome, procedimento, preferencia_horario, situacao, criado_em, "
				+ "atualizado_em) VALUES (?, ?, ?, ?, ?, ?, 'pre_agendado', ?, ?) ON CONFLICT DO NOTHING RETURNING id")
				.params(conversaId, numeroId, chave, resumo.nome(), resumo.procedimento(), resumo.preferenciaHorario(), agora, agora)
				.query(Long.class).optional().orElse(null);
	}

	private String chave(long conversaId, @Nullable Long ultimaMensagemId, long pedidoDbId) {
		if (ultimaMensagemId == null) {
			return "pedido:" + pedidoDbId;
		}
		String waMsgId = jdbc.sql("SELECT wa_msg_id FROM mensagem WHERE id = ? AND conversa_id = ?").params(ultimaMensagemId, conversaId)
				.query(String.class).optional().orElse(null);
		return waMsgId != null && !waMsgId.isEmpty() ? waMsgId : "mensagem:" + ultimaMensagemId;
	}

	/** O pré-agendamento mais recente da conversa que ainda está pré-agendado; nulo se não há. Não é o do aviso (esse vem da referência do evento, {@link #daConversa}). */
	@Nullable
	Resumo preAgendadoDaConversa(long conversaId) {
		return jdbc.sql("SELECT nome, procedimento, preferencia_horario FROM proximo_passo WHERE conversa_id = ? AND situacao = 'pre_agendado' "
				+ "ORDER BY id DESC LIMIT 1").param(conversaId)
				.query((rs, i) -> new Resumo(rs.getString("nome"), rs.getString("procedimento"), rs.getString("preferencia_horario")))
				.optional().orElse(null);
	}

	/** O resumo da linha {@code id} desta conversa (o que a transferência trouxe), para o aviso e o detalhe; nulo se não há (expurgada, ou de outra). */
	@Nullable
	public Resumo daConversa(long conversaId, long id) {
		return jdbc.sql("SELECT nome, procedimento, preferencia_horario FROM proximo_passo WHERE id = ? AND conversa_id = ?").params(id, conversaId)
				.query((rs, i) -> new Resumo(rs.getString("nome"), rs.getString("procedimento"), rs.getString("preferencia_horario")))
				.optional().orElse(null);
	}

	/** Os números do Início: só os dos números do cliente do contexto (o filtro por {@code numero_id} e o RLS), nenhum de outro. */
	public Contagem contar() {
		return jdbc.sql("SELECT count(*) FILTER (WHERE situacao = 'pre_agendado') AS pre, count(*) FILTER (WHERE situacao = 'marcado') AS marcados "
				+ "FROM proximo_passo WHERE numero_id IN (SELECT id FROM numero)").query((rs, i) -> new Contagem(rs.getLong("pre"), rs.getLong("marcados")))
				.single();
	}

	/**
	 * Os pré-agendamentos e marcados criados em {@code [inicio, fim)} (datas ISO do banco, como os indicadores), só dos números do cliente do contexto; os cancelados não
	 * contam. É o que o relatório (spec R, D4) mostra para o período.
	 */
	public Contagem contar(String inicio, String fim) {
		return jdbc.sql("SELECT count(*) FILTER (WHERE situacao = 'pre_agendado') AS pre, count(*) FILTER (WHERE situacao = 'marcado') AS marcados "
				+ "FROM proximo_passo WHERE numero_id IN (SELECT id FROM numero) AND criado_em >= ? AND criado_em < ?").params(inicio, fim)
				.query((rs, i) -> new Contagem(rs.getLong("pre"), rs.getLong("marcados"))).single();
	}
}
