package br.com.confirmia.assistente.atendimento;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * "Esperando a equipe": a definição única do indicador (spec U5, lote 4, U9). Toda tela e todo número que mostram "esperando a equipe" leem daqui: o menu, o Início e o "Esperando você" do
 * painel do cliente, a fila geral e a lista de conversas da equipe, a lista de Clientes, a ficha e o resumo do Assistente.
 *
 * <p>
 * <b>Definição:</b> a conversa foi passada para a equipe (pela IA ou pelo sistema) e a equipe ainda não respondeu desde então. No banco é {@code estado = 'humano'} com
 * {@code aguardando_humano_desde} preenchido (a resposta da equipe apaga a marca). Ficam de fora os contatos que a IA não responde (a lista do G3) e os bloqueados.
 *
 * <p>
 * <b>Não é</b> "sem resposta agora" ({@code SemRespostaAgora}): aquele conta a conversa cuja última mensagem é do contato há mais de 15 min, esteja ou não com a equipe.
 *
 * <p>
 * Os dois consumidores de SQL cru usam {@link #condicao(String, String)}; quem só quer o número usa {@link #contar(JdbcClient, Long)}. Sob RLS: lê só o cliente do contexto.
 */
public final class EsperandoAEquipe {

	private EsperandoAEquipe() {
	}

	/**
	 * O trecho de WHERE da definição. {@code atendimento} é o alias de {@code atendimento_conversa} e {@code conversa} o de {@code conversa}, já unidas por {@code conversa_id}.
	 */
	public static String condicao(String atendimento, String conversa) {
		return atendimento + ".estado = 'humano' AND " + atendimento + ".aguardando_humano_desde IS NOT NULL AND " + ContatosIgnorados.semIgnorados(conversa)
				+ " AND NOT EXISTS (SELECT 1 FROM bloqueio_contato b WHERE b.numero_id = " + conversa + ".numero_id AND "
				+ ContatosIgnorados.chaveSql("b.jid") + " = " + ContatosIgnorados.chaveSql(conversa + ".jid") + ")";
	}

	/** O FROM com os dois aliases usados por {@link #condicao(String, String)}: {@code a} (atendimento_conversa) e {@code c} (conversa). */
	public static final String DE = "FROM atendimento_conversa a JOIN conversa c ON c.id = a.conversa_id";

	/** Quantas conversas esperam a equipe, de um número ({@code numeroId}) ou de todos os do cliente ({@code null}). */
	public static long contar(JdbcClient jdbc, @Nullable Long numeroId) {
		String sql = "SELECT count(*) " + DE + " WHERE " + condicao("a", "c") + (numeroId == null ? "" : " AND c.numero_id = ?");
		var consulta = jdbc.sql(sql);
		return (numeroId == null ? consulta : consulta.param(numeroId)).query(Long.class).single();
	}
}
