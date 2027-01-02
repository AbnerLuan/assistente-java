package br.com.confirmia.assistente.atendimento;

import java.math.BigInteger;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.RetencaoDaAgenda;
import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.whatsapp.Jids;

/**
 * Retenção dos dados de clientes do atendimento (retencao.py, spec 08) e exclusão por titular.
 *
 * <ul>
 * <li>Todo dia às 04:00 (hora local do Clock; o laço é do {@link TarefasDoAtendimento}): apaga as mensagens das conversas do
 * atendimento com mais de RETENCAO_MENSAGENS_DIAS e os pedidos concluídos há mais de RETENCAO_PEDIDOS_DIAS. O
 * {@code ultima_msg_cliente_id} de um pedido cuja mensagem saiu vira NULL (FK da 0005). Os comandos dos colaboradores (spec 27)
 * concluídos há mais de RETENCAO_PEDIDOS_DIAS também saem.</li>
 * <li>O webhook_evento e o mensagem_enviada têm o expurgo próprio (spec 18).</li>
 * <li>O atendimento_evento e o uso ficam (sem conteúdo de mensagem).</li>
 * </ul>
 *
 * Lido na subida, só no ATENDIMENTO: de 1 a 3650 dias, só com 1 a 4 dígitos ASCII; fora disso a subida cai sem citar o valor.
 */
@Component
@NoPerfilAtendimento
public class Retencao {

	private static final Logger log = LoggerFactory.getLogger(Retencao.class);
	static final int MENSAGENS_DIAS_PADRAO = 180;
	static final int PEDIDOS_DIAS_PADRAO = 90;
	static final int DIAS_MIN = 1;
	static final int DIAS_MAX = 3650;
	static final int HORA_DO_EXPURGO = 4;
	static final int ENVIOS_PAINEL_DIAS = 30;
	static final int ENVIO_EM_MASSA_DIAS = 90;
	/** O jid é o telefone do cliente: no uso, que não tem FK e sobrevive à conversa, ele vira isto. */
	static final String JID_APAGADO = "(apagado)";
	private static final Pattern DIAS = Pattern.compile("[0-9]{1,4}");
	/** O {@code \s} do Python (str.isspace) sem o hífen, que o padrão põe à parte. */
	private static final String ESPACOS_DO_PYTHON = "\\t-\\r\\x1c- \\u0085\\u00a0\\u1680\\u2000-\\u200a\\u2028\\u2029\\u202f\\u205f\\u3000";
	private static final String SEPARADORES = "[" + ESPACOS_DO_PYTHON + "\\-().+]*";

	/** O ErroConfiguracao do retencao.py: derruba a subida. */
	public static class ErroConfiguracao extends RuntimeException {

		public ErroConfiguracao(String mensagem) {
			super(mensagem);
		}
	}

	private final JdbcClient jdbc;
	private final EstadoDaConversa estado;
	private final ComandosDoAtendente comandos;
	private final HashDaSupressao supressao;
	private final RetencaoDaAgenda agenda;
	private final Clock relogio;
	private final int mensagensDias;
	private final int pedidosDias;

	Retencao(JdbcClient jdbc, EstadoDaConversa estado, ComandosDoAtendente comandos, HashDaSupressao supressao, RetencaoDaAgenda agenda, Clock relogio,
			@Value("${assistente.atendimento.retencao-mensagens-dias:}") String mensagensDias,
			@Value("${assistente.atendimento.retencao-pedidos-dias:}") String pedidosDias) {
		this.jdbc = jdbc;
		this.estado = estado;
		this.comandos = comandos;
		this.supressao = supressao;
		this.agenda = agenda;
		this.relogio = relogio;
		this.mensagensDias = lerDias("RETENCAO_MENSAGENS_DIAS", mensagensDias, MENSAGENS_DIAS_PADRAO);
		this.pedidosDias = lerDias("RETENCAO_PEDIDOS_DIAS", pedidosDias, PEDIDOS_DIAS_PADRAO);
	}

	/** O valor lido nunca vai para a mensagem de erro. */
	public int lerDias(String nome, String valor, int padrao) {
		String limpo = PythonTexto.strip(valor == null ? "" : valor);
		if (limpo.isEmpty()) {
			return padrao;
		}
		if (!DIAS.matcher(limpo).matches() || Integer.parseInt(limpo) < DIAS_MIN || Integer.parseInt(limpo) > DIAS_MAX) {
			throw new ErroConfiguracao(nome + " precisa ser um número de dias de " + DIAS_MIN + " a " + DIAS_MAX);
		}
		return Integer.parseInt(limpo);
	}

	private static String limite(LocalDateTime momento, int dias) {
		return Tempo.formatar(momento.minusDays(dias));
	}

	/** Apaga o que passou da retenção; o que tem exatamente o prazo fica. Devolve as contagens. */
	public Map<String, Long> expurgar(LocalDateTime momento) {
		return estado.emTransacao(() -> {
			// Só as conversas deste módulo: as de outro destino (agente, serviço) não são do atendimento
			long mensagens = jdbc.sql("DELETE FROM mensagem WHERE criado_em < ? AND conversa_id IN "
					+ "(SELECT id FROM conversa WHERE destino_tipo = 'MODULO' AND destino_modulo = ?)")
					.params(limite(momento, mensagensDias), EstadoDaConversa.NOME).update();
			// Em aberto (concluido_em NULL) nunca: o agendador ainda vai gravar o resultado
			long pedidos = jdbc.sql("DELETE FROM atendimento_pedido WHERE concluido_em IS NOT NULL AND concluido_em < ?")
					.param(limite(momento, pedidosDias)).update();
			// O comando em aberto também fica: a tarefa ainda vai responder (ou a subida, concluir)
			long comandosApagados = jdbc.sql("DELETE FROM atendimento_comando WHERE concluido_em IS NOT NULL AND concluido_em < ?")
					.param(limite(momento, pedidosDias)).update();
			// Spec 25: a reserva 'incerto' ou sem mensagem (a retenção a soltou) com mais de 30 dias; a 'enviado' com mensagem
			// fica enquanto a mensagem existir
			long enviosPainel = jdbc.sql("DELETE FROM atendimento_envio_painel WHERE (estado = 'incerto' OR mensagem_id IS NULL) "
					+ "AND criado_em < ?").param(limite(momento, ENVIOS_PAINEL_DIAS)).update();
			// Spec 26: os lotes encerrados há mais de 90 dias saem com os itens (ON DELETE CASCADE): são telefones
			long enviosEmMassa = jdbc.sql("DELETE FROM atendimento_envio_lote WHERE estado IN ('cancelado','concluido') "
					+ "AND encerrado_em < ?").param(limite(momento, ENVIO_EM_MASSA_DIAS)).update();
			// VR: as reservas da retomada (o teto de 30 dias por contato só olha o último mês); a marca "sem retomada" nunca expira com o tempo.
			// Fora do mapa de contagens (o conjunto de chaves é contrato): a linha some com a conversa (ON DELETE CASCADE) ou aqui
			long retomadas = jdbc.sql("DELETE FROM retomada_envio WHERE reservada_em < ?").param(limite(momento, ENVIO_EM_MASSA_DIAS)).update();
			if (retomadas > 0) {
				log.info("Atendimento: {} reserva(s) de retomada expurgada(s)", retomadas);
			}
			// VP (D12.5): o resumo do pré-agendamento (nome e telefone da conversa) vai com o mesmo prazo das mensagens; fora do mapa de contagens
			long proximosPassos = jdbc.sql("DELETE FROM proximo_passo WHERE criado_em < ?").param(limite(momento, mensagensDias)).update();
			if (proximosPassos > 0) {
				log.info("Atendimento: {} resumo(s) de próximo passo expurgado(s)", proximosPassos);
			}
			// Spec AGD (DAGD.12): a proposta vencida perde o texto; o registro do recado (ids e estado) sai com o prazo dos pedidos
			jdbc.sql("UPDATE agenda_recado SET estado = 'vencida', texto = NULL, pedida_por = NULL, concluido_em = ? WHERE estado = 'aberta' AND expira_em < ?")
					.params(momento.atZone(relogio.getZone()).toOffsetDateTime(), momento.atZone(relogio.getZone()).toOffsetDateTime()).update();
			// O envio que passou do prazo é encerrado aqui também (cliente suspenso ou laço parado): o texto sai e nada mais é enviado
			var limiteDoEnvio = momento.atZone(relogio.getZone()).toOffsetDateTime().minus(RecadoNoCanal.PRAZO_DO_ENVIO);
			jdbc.sql("UPDATE agenda_recado_item SET estado = CASE WHEN estado = 'enviando' THEN 'incerta' ELSE 'pulada' END, "
					+ "motivo = CASE WHEN estado = 'pendente' THEN 'passou do prazo de envio' ELSE motivo END WHERE estado IN ('pendente', 'enviando') "
					+ "AND recado_id IN (SELECT id FROM agenda_recado WHERE estado = 'enviando' AND confirmado_em <= ?)").params(limiteDoEnvio).update();
			jdbc.sql("UPDATE agenda_recado SET estado = 'concluida', texto = NULL, concluido_em = ? WHERE estado = 'enviando' AND confirmado_em <= ?")
					.params(momento.atZone(relogio.getZone()).toOffsetDateTime(), limiteDoEnvio).update();
			jdbc.sql("DELETE FROM agenda_recado WHERE estado <> 'enviando' AND criado_em < ?")
					.param(momento.minusDays(pedidosDias).atZone(relogio.getZone()).toOffsetDateTime()).update();
			// Spec AG1 (D14): a agenda tem o prazo próprio e as contagens dela vão a log; o conjunto de chaves deste mapa é contrato
			agenda.expurgar(momento.atZone(relogio.getZone()).toInstant());
			var contagens = new LinkedHashMap<String, Long>();
			contagens.put("mensagens", mensagens);
			contagens.put("pedidos", pedidos);
			contagens.put("comandos", comandosApagados);
			contagens.put("envios_painel", enviosPainel);
			contagens.put("envios_em_massa", enviosEmMassa);
			return contagens;
		});
	}

	/** Segundos até o próximo 04:00 do relógio; às 04:00:00 em ponto, o de amanhã. */
	public double segundosAteOExpurgo(LocalDateTime momento) {
		LocalDateTime proximo = momento.toLocalDate().atTime(HORA_DO_EXPURGO, 0);
		if (!proximo.isAfter(momento)) {
			proximo = proximo.plusDays(1);
		}
		return java.time.Duration.between(momento, proximo).toNanos() / 1e9;
	}

	/** O {@code type(valor) is int and valor == conversa_id}: True (booleano) não conta como a conversa 1. */
	public boolean citamAConversa(String fontesJson, long conversaId) {
		Object fontes;
		try {
			fontes = fontesJson == null || fontesJson.isEmpty() ? List.of() : JsonDoPythonLido.ler(fontesJson);
		}
		catch (RuntimeException invalido) {
			return false;
		}
		if (!(fontes instanceof List<?> lista)) {
			return false;
		}
		for (Object fonte : lista) {
			Object argumentos = fonte instanceof Map<?, ?> mapa ? mapa.get("argumentos") : null;
			Object valor = argumentos instanceof Map<?, ?> mapaArgumentos ? mapaArgumentos.get("conversa_id") : null;
			if (valor instanceof BigInteger inteiro && inteiro.equals(BigInteger.valueOf(conversaId))) {
				return true;
			}
		}
		return false;
	}

	/**
	 * O telefone com separadores entre os dígitos (espaço, tab, nbsp, traço, parêntese, ponto, +), sobre o texto original e sem dígito
	 * colado antes nem depois: 15542999990001 não é o telefone 5542999990001, mas "pedido 12 (41) 99999-0001" ainda é.
	 */
	public Pattern padraoDoTelefone(String forma) {
		var padrao = new StringBuilder("(?<!\\p{Nd})");
		boolean primeiro = true;
		for (int i = 0; i < forma.length();) {
			int c = forma.codePointAt(i);
			i += Character.charCount(c);
			if (!primeiro) {
				padrao.append(SEPARADORES);
			}
			primeiro = false;
			padrao.append(Pattern.quote(new String(Character.toChars(c))));
		}
		return Pattern.compile(padrao.append("(?!\\p{Nd})").toString());
	}

	/**
	 * Apaga (todas as mensagens de) os fios da assistente técnica que citam a conversa do titular nas fontes (argumento conversa_id)
	 * ou cujo texto contém o telefone dele (só dígitos, ignorando espaço, traço, parêntese, ponto e +). Fio que não cita o titular
	 * fica. Devolve quantos fios. Dentro da transação.
	 */
	private long apagarFiosDaAssistente(Long conversaId, List<String> formasDoTelefone, String jid) {
		var padroes = new ArrayList<Pattern>();
		for (String forma : formasDoTelefone) {
			padroes.add(padraoDoTelefone(forma));
		}
		record Mensagem(String fioId, String texto, String fontes) {
		}
		List<Mensagem> mensagens = jdbc.sql("SELECT id, fio_id, texto, fontes_json FROM assistente_tecnica_mensagem")
				.query((rs, i) -> new Mensagem(rs.getString("fio_id"), rs.getString("texto"), rs.getString("fontes_json"))).list();
		Set<String> candidatos = new LinkedHashSet<>();
		for (Mensagem m : mensagens) {
			if (conversaId != null && m.fontes() != null && !m.fontes().isEmpty() && citamAConversa(m.fontes(), conversaId)) {
				candidatos.add(m.fioId());
				continue;
			}
			String texto = m.texto() == null ? "" : m.texto();
			if (!padroes.isEmpty()) {
				if (padroes.stream().anyMatch(p -> p.matcher(texto).find())) {
					candidatos.add(m.fioId());
				}
			}
			else if (jid != null && !jid.isEmpty() && texto.contains(jid)) {
				candidatos.add(m.fioId());
			}
		}
		for (String fioId : candidatos) {
			jdbc.sql("DELETE FROM assistente_tecnica_mensagem WHERE fio_id = ?").param(fioId).update();
		}
		return candidatos.size();
	}

	/**
	 * Apaga a conversa do cliente neste número; mensagens, pedidos, estado e eventos saem pelo ON DELETE CASCADE. O bloqueio do
	 * contato fica (é o pedido de não ser atendido). Quem chama segura o lock da conversa. Devolve as contagens (zeros se não há
	 * conversa). Os fios da assistente técnica (spec 42) que citam o titular também saem (assistente_fios).
	 */
	public Map<String, Long> apagarTitular(long numeroId, String jid) {
		return estado.emTransacao(() -> {
			// Spec 26: os itens deste telefone nos lotes do número (o item pulado nem tem conversa). O jid vem muitas vezes sem o
			// nono dígito e o item pendente guarda o telefone com ele: as duas formas
			String telefone = Jids.telefoneDoJid(jid);
			List<String> formas = telefone != null ? comandos.formasDoTelefone(telefone) : List.of(jid);
			String marcas = String.join(",", java.util.Collections.nCopies(formas.size(), "?"));
			var parametros = new ArrayList<Object>();
			parametros.add(jid);
			parametros.addAll(formas);
			parametros.add(numeroId);
			jdbc.sql("DELETE FROM atendimento_envio_item WHERE (jid = ? OR telefone IN (" + marcas + ")) AND lote_id IN "
					+ "(SELECT id FROM atendimento_envio_lote WHERE numero_id = ?)").params(parametros).update();
			// Spec O, O3: a linha de "Não é cliente" (contato_ignorado) é dado do titular e sai com ele, com ou sem o nono dígito; o bloqueio ("Pediu para não ser
			// atendido") é a lista de supressão e fica, como logo abaixo
			jdbc.sql("DELETE FROM contato_ignorado WHERE numero_id = ? AND " + ContatosIgnorados.chaveSql("contato") + " = "
					+ ContatosIgnorados.chaveSql("?::text"))
					.params(numeroId, jid).update();
			// VR (LGPD): a lista de supressão fica (apagá-la voltaria a mandar mensagem a quem pediu para parar), mas sem o telefone em claro:
			// o jid vira "hmac1:<hex>" (HMAC com o segredo da instalação, por cliente) e a conferência de elegibilidade da retomada casa também por esse valor
			// Idempotente: se o hash já existe (excluído, voltou, pediu para parar de novo e foi excluído outra vez), o INSERT não faz nada e o DELETE tira o jid em claro
			// O valor sai do Java (o segredo nunca vai ao banco): só se há marca em claro a trocar
			boolean marcaEmClaro = jdbc.sql("SELECT count(*) FROM contato_sem_retomada WHERE numero_id = ? AND jid = ?").params(numeroId, jid)
					.query(Long.class).single() > 0;
			if (marcaEmClaro) {
				if (!supressao.temSegredo()) {
					log.warn("RETOMADA_SUPRESSAO_SEGREDO ausente: a marca 'sem retomada' da exclusão por titular ficou com o hash sem segredo (sha256:)");
				}
				jdbc.sql("INSERT INTO contato_sem_retomada (numero_id, jid, origem, criado_em) SELECT numero_id, ?, origem, criado_em "
						+ "FROM contato_sem_retomada WHERE numero_id = ? AND jid = ? ON CONFLICT DO NOTHING")
						.params(supressao.valorParaGravar(ContextoDoCliente.exigir().valor(), jid), numeroId, jid).update();
				jdbc.sql("DELETE FROM contato_sem_retomada WHERE numero_id = ? AND jid = ?").params(numeroId, jid).update();
			}
			// Spec AGD: o telefone de quem comandou a agenda pelo privado sai dos registros dela, com ou sem conversa e com ou sem o nono dígito. O comando fica (sem o
			// telefone): é ele que impede a mesma mensagem de rodar de novo. O recado do canal sai com os itens
			jdbc.sql(
					"UPDATE agenda_comando SET grupo_jid = ?, pergunta_wa_msg_id = NULL, concluido_em = coalesce(concluido_em, criado_em) WHERE numero_id = ? AND "
							+ ContatosIgnorados.chaveSql("grupo_jid") + " = " + ContatosIgnorados.chaveSql("?::text"))
					.params(JID_APAGADO, numeroId, jid).update();
			jdbc.sql("DELETE FROM agenda_recado WHERE numero_id = ? AND " + ContatosIgnorados.chaveSql("canal_jid") + " = "
					+ ContatosIgnorados.chaveSql("?::text"))
					.params(numeroId, jid).update();
			jdbc.sql("UPDATE agenda_recado SET pedida_por = NULL WHERE numero_id = ? AND " + ContatosIgnorados.chaveSql("pedida_por") + " = "
					+ ContatosIgnorados.chaveSql("?::text")).params(numeroId, jid).update();
			Long conversaId = jdbc.sql("SELECT id FROM conversa WHERE numero_id = ? AND jid = ?").params(numeroId, jid)
					.query(Long.class).optional().orElse(null);
			// Spec AG1 (D14, DA19): os compromissos da conversa e os sem conversa com o telefone do titular perdem nome, telefone e observação; horário e situação ficam (indicadores)
			agenda.anonimizarTitular(numeroId, conversaId, telefone != null ? formas : List.of());
			// Spec 42: os fios da assistente técnica que citam a conversa ou o telefone saem inteiros
			long fios = apagarFiosDaAssistente(conversaId, telefone != null ? formas : List.of(), jid);
			var contagem = new LinkedHashMap<String, Long>();
			if (conversaId == null) {
				contagem.put("conversas", 0L);
				contagem.put("mensagens", 0L);
				contagem.put("pedidos", 0L);
				contagem.put("eventos", 0L);
				contagem.put("uso_anonimizado", 0L);
				contagem.put("assistente_fios", fios);
				return contagem;
			}
			contagem.put("conversas", 1L);
			contagem.put("assistente_fios", fios);
			contagem.put("mensagens", contar("SELECT count(*) FROM mensagem WHERE conversa_id = ?", conversaId));
			contagem.put("pedidos", contar("SELECT count(*) FROM atendimento_pedido WHERE conversa_id = ?", conversaId));
			contagem.put("eventos", contar("SELECT count(*) FROM atendimento_evento WHERE conversa_id = ?", conversaId));
			contagem.put("uso_anonimizado",
					(long) jdbc.sql("UPDATE uso SET jid = ? WHERE conversa_id = ?").params(JID_APAGADO, conversaId).update());
			jdbc.sql("DELETE FROM conversa WHERE id = ? AND numero_id = ?").params(conversaId, numeroId).update();
			return contagem;
		});
	}

	private long contar(String sql, long conversaId) {
		return jdbc.sql(sql).param(conversaId).query(Long.class).single();
	}
}
