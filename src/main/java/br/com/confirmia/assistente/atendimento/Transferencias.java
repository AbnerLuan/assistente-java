package br.com.confirmia.assistente.atendimento;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.canal.Canais;
import br.com.confirmia.assistente.canal.Envio;
import br.com.confirmia.assistente.canal.NumeroDoCanal;
import br.com.confirmia.assistente.historico.ExibicaoDeMensagem;
import org.jspecify.annotations.Nullable;

import br.com.confirmia.assistente.base.json.JsonDoPythonLido;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.concorrencia.TravasDeEnvio;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import br.com.confirmia.assistente.base.whatsapp.Jids;

/**
 * Transferência para o atendente (transferencia.py, spec 07): os gatilhos automáticos, o aviso à equipe no grupo interno do número
 * e o texto dele. A mudança de estado é {@link EstadoDaConversa#transferir}; quem dispara as automáticas é o agendador (12b).
 *
 * <p>
 * O aviso ao grupo sai pela instância do próprio número, sob o lock (numero_id, grupo_interno_jid) e a trava de envio do destino:
 * nunca dois locks de conversa ao mesmo tempo (garantia 7). No ATENDIMENTO o grupo não tem linha em {@code conversa}, então a
 * mensagem_enviada do aviso fica com conversa_id nulo; o eco dele é reconhecido pelo key.id e as mensagens de grupo continuam
 * ignoradas pelo módulo. O texto do aviso só leva dados desta conversa e nunca vai para o log.
 */
@Component
@NoPerfilAtendimento
public class Transferencias {

	private static final Logger log = LoggerFactory.getLogger(Transferencias.class);

	private final RecadoNoCanal recadoNoCanal;

	/** Motivo gravado nas automáticas → o texto que a equipe lê no aviso e no painel. */
	public static final Map<String, String> AUTOMATICAS = automaticas();
	public static final String MOTIVO_PERGUNTA_DE_SAUDE = "pergunta_de_saude";
	/** O motivo gravado, no lugar do texto livre da IA, nos números com nicho (D12/D17: o motivo livre pode ter dado de saúde). */
	public static final String MOTIVO_GENERICO = "transferencia";
	/** Motivos cujo aviso à equipe não repete a última mensagem do contato, em qualquer número (D12: dado de saúde não vai para o grupo do WhatsApp). */
	private static final java.util.Set<String> MOTIVOS_SEM_ULTIMA_MENSAGEM = java.util.Set.of(MOTIVO_PERGUNTA_DE_SAUDE, "pre_agendamento");

	/**
	 * Num número com nicho (saúde e estética, D12/D17) o motivo livre da IA pode carregar o que a pessoa contou e iria ao banco, ao evento e ao aviso do
	 * grupo: só os códigos conhecidos ({@link #AUTOMATICAS}) passam, o resto vira {@link #MOTIVO_GENERICO}. Sem nicho o motivo fica como veio.
	 */
	public static String motivoParaGravar(String motivo, boolean comNicho) {
		if (!comNicho) {
			return motivo;
		}
		String codigo = normalizarMotivo(motivo);
		return AUTOMATICAS.containsKey(codigo) ? codigo : MOTIVO_GENERICO;
	}

	/** O motivo em minúsculas, sem acento e com espaço ou hífen virando {@code _} ("Pergunta de saúde" → {@code pergunta_de_saude}); null vira vazio. */
	public static String normalizarMotivo(String motivo) {
		if (motivo == null) {
			return "";
		}
		String semAcento = java.text.Normalizer.normalize(motivo.strip().toLowerCase(java.util.Locale.ROOT), java.text.Normalizer.Form.NFD)
				.replaceAll("\\p{M}+", "");
		return semAcento.replaceAll("[\\s-]+", "_");
	}

	/** Na ordem do dict do Python: a ordem sai no painel (spec 15). */
	private static Map<String, String> automaticas() {
		var m = new java.util.LinkedHashMap<String, String>();
		m.put("limite_hora", "limite de respostas por hora");
		m.put("erro_ia", "falhas seguidas do sistema da empresa");
		m.put("muitos_turnos", "muitas respostas automáticas seguidas");
		m.put("sem_telefone", "cliente sem telefone identificado");
		// Spec 12, só no provedor nuvem: o gasto do dia da conversa chegou no limite diário
		m.put("limite_custo", "limite de custo do dia");
		// Spec 28, só no gateway da empresa: o recibo diz que não há associação ou cadastro, sem mensagem ao cliente
		m.put("nao_associado", "contato não associado no sistema da empresa");
		m.put("falha_cadastro", "problema de cadastro no sistema da empresa");
		// Spec "Atendimento que vende", VE (D12): a IA do nicho de estética não responde sobre saúde, passa à equipe com este motivo
		m.put(MOTIVO_PERGUNTA_DE_SAUDE, "pergunta de saúde (a equipe responde)");
		// VP (D13), só com o provedor nuvem: a IA coletou nome, procedimento e preferência e passa à equipe com o resumo
		m.put(ProximoPasso.MOTIVO, "pré-agendamento: a cliente quer marcar");
		return java.util.Collections.unmodifiableMap(m);
	}
	static final String SEM_MOTIVO = "(sem motivo)";
	static final int LIMITE_ULTIMA_MENSAGEM = 100;
	private static final Map<String, String> MARCADORES = Map.of("imagem", "[imagem]", "audio", "[áudio]", "midia", "[mídia]");

	private final JdbcClient jdbc;
	private final ConfigDoAtendimento configs;
	private final EstadoDaConversa estado;
	private final Canais canais;
	private final RepositorioDeNumeros numeros;
	private final LocksDeConversa locks;
	private final TravasDeEnvio travas;
	private ProximosPassos proximosPassos;

	Transferencias(JdbcClient jdbc, ConfigDoAtendimento configs, EstadoDaConversa estado, Canais canais,
			RepositorioDeNumeros numeros, LocksDeConversa locks, TravasDeEnvio travas, RecadoNoCanal recadoNoCanal) {
		this.recadoNoCanal = recadoNoCanal;
		this.jdbc = jdbc;
		this.configs = configs;
		this.estado = estado;
		this.canais = canais;
		this.numeros = numeros;
		this.locks = locks;
		this.travas = travas;
	}

	/** Por método (não pelo construtor): o resumo do pré-agendamento (VP) é de uma fatia e o construtor segue o de sempre (a regra 2 de arquitetura congela a assinatura dele). */
	@Autowired
	void proximosPassos(ProximosPassos proximosPassos) {
		this.proximosPassos = proximosPassos;
	}

	// --- Gatilhos automáticos ---

	/**
	 * Quando a conversa voltou para a IA pela última vez (painel, #ia, timeout): o que veio antes disso já foi resolvido por um
	 * atendente e não conta para as automáticas.
	 */
	private String ultimaVoltaAIa(long conversaId) {
		return jdbc.sql("SELECT max(criado_em) FROM atendimento_evento WHERE conversa_id = ? AND para = 'ia'").param(conversaId)
				.query(String.class).optional().orElse(null);
	}

	/**
	 * Respostas da IA desde {@code desde} (o agendador passa 24 horas atrás) sem mensagem do atendente: as rodadas de {@code assistant} depois da última {@code atendente} da
	 * conversa (todas, se não houver) e depois da última volta à IA. Até 3 mensagens seguidas da IA são uma resposta só (spec RS).
	 */
	public int turnosDaIa(long conversaId, String desde) {
		long ultima = jdbc.sql("SELECT coalesce(max(id), 0) FROM mensagem WHERE conversa_id = ? AND papel = 'atendente'")
				.param(conversaId).query(Long.class).single();
		String volta = ultimaVoltaAIa(conversaId);
		// A mensagem anterior é olhada na conversa inteira: o corte de desde no meio de uma resposta não a conta outra vez
		String sql = "SELECT count(*) FROM mensagem m WHERE m.conversa_id = ? AND m.papel = 'assistant' AND m.id > ? AND m.criado_em >= ? "
				+ "AND coalesce((SELECT a.papel FROM mensagem a WHERE a.conversa_id = m.conversa_id AND a.id < m.id ORDER BY a.id DESC LIMIT 1), '') <> 'assistant'";
		var comando = volta != null && !volta.isEmpty() ? jdbc.sql(sql + " AND m.criado_em > ?").params(conversaId, ultima, desde, volta)
				: jdbc.sql(sql).params(conversaId, ultima, desde);
		return comando.query(Integer.class).single();
	}

	/**
	 * Os dois pedidos reais concluídos mais recentes da conversa (depois da última volta à IA) falharam. O 'interrompido' (o bot
	 * caiu ou desligou durante a chamada) não conta nem como falha nem como sucesso. Pedido com resposta válida conta como sucesso,
	 * mesmo descartado depois: o endpoint respondeu.
	 */
	public boolean falhasSeguidas(long conversaId) {
		String sql = "SELECT erro FROM atendimento_pedido WHERE conversa_id = ? AND modo = 'real' AND concluido_em IS NOT NULL "
				+ "AND coalesce(erro, '') != 'interrompido'";
		String volta = ultimaVoltaAIa(conversaId);
		var comando = volta != null && !volta.isEmpty()
				? jdbc.sql(sql + " AND iniciado_em >= ? ORDER BY id DESC LIMIT 2").params(conversaId, volta)
				: jdbc.sql(sql + " ORDER BY id DESC LIMIT 2").params(conversaId);
		List<String> erros = comando.query((rs, i) -> rs.getString("erro")).list();
		return erros.size() == 2 && erros.stream().allMatch(erro -> erro != null && !erro.isEmpty());
	}

	// --- Aviso à equipe ---

	/** A conversa já passou alguma vez para o atendente por esta automática. */
	public boolean jaTransferidaPor(long conversaId, String motivo) {
		List<String> dados = jdbc.sql("SELECT dados_json FROM atendimento_evento WHERE conversa_id = ? AND tipo = 'estado_alterado' "
				+ "AND para = 'humano' AND origem = 'sistema'").param(conversaId).query(String.class).list();
		for (String json : dados) {
			Object lido = JsonDoPythonLido.ler(json == null || json.isEmpty() ? "{}" : json);
			if (lido instanceof Map<?, ?> mapa && motivo.equals(mapa.get("motivo"))) {
				return true;
			}
		}
		return false;
	}

	/**
	 * O motivo do endpoint é interno (vai para a equipe, nunca ao cliente) e aparece como veio; o das automáticas ({@code automatica}:
	 * a transferência foi do sistema) vira um texto fixo. Pela origem, e não pelo valor: a empresa pode mandar um motivo livre igual
	 * a um código.
	 */
	public String motivoParaEquipe(@Nullable String motivo, boolean automatica) {
		if (automatica && motivo != null && AUTOMATICAS.containsKey(motivo)) {
			return AUTOMATICAS.get(motivo);
		}
		String texto = umaLinha(motivo);
		return texto.isEmpty() ? SEM_MOTIVO : texto;
	}

	/** A última passagem da conversa para o atendente foi automática (origem 'sistema'). */
	public boolean transferidaPeloSistema(long conversaId) {
		String origem = jdbc.sql("SELECT origem FROM atendimento_evento WHERE conversa_id = ? AND tipo = 'estado_alterado' "
				+ "AND para = 'humano' ORDER BY id DESC LIMIT 1").param(conversaId).query(String.class).optional().orElse(null);
		return "sistema".equals(origem);
	}

	public String motivoDaConversa(long conversaId, @Nullable String motivo) {
		return motivoParaEquipe(motivo, transferidaPeloSistema(conversaId));
	}

	/**
	 * O motivo para quem não vê o texto das conversas (spec P, D17.1): só o rótulo fixo das automáticas conhecidas; o motivo livre (que a IA ou a equipe escreveram, e pode ter dado
	 * de saúde) vira {@code null}.
	 */
	public @Nullable String motivoSoRotulo(long conversaId, @Nullable String motivo) {
		return motivo != null && transferidaPeloSistema(conversaId) ? AUTOMATICAS.get(motivo) : null;
	}

	/**
	 * 5542999998888@s.whatsapp.net → 42 99999-8888; sem o nono dígito (12 dígitos) → 42 9999-8888; de fora do Brasil,
	 * +&lt;dígitos&gt;. Null se o jid não tem telefone (@lid).
	 */
	public String formatarTelefone(String jid) {
		String telefone = Jids.telefoneDoJid(jid);
		if (telefone == null) {
			return null;
		}
		if (telefone.startsWith("55") && telefone.length() == 13) {
			return telefone.substring(2, 4) + " " + telefone.substring(4, 9) + "-" + telefone.substring(9);
		}
		if (telefone.startsWith("55") && telefone.length() == 12) {
			return telefone.substring(2, 4) + " " + telefone.substring(4, 8) + "-" + telefone.substring(8);
		}
		return "+" + telefone;
	}

	/** O {@code " ".join(texto.split())} do Python: as palavras separadas por espaço do Python, unidas por um espaço. */
	static String umaLinha(@Nullable String texto) {
		if (texto == null) {
			return "";
		}
		var palavras = new ArrayList<String>();
		var atual = new StringBuilder();
		for (int i = 0; i < texto.length();) {
			int c = texto.codePointAt(i);
			i += Character.charCount(c);
			if (PythonTexto.espaco(c)) {
				if (!atual.isEmpty()) {
					palavras.add(atual.toString());
					atual.setLength(0);
				}
			}
			else {
				atual.appendCodePoint(c);
			}
		}
		if (!atual.isEmpty()) {
			palavras.add(atual.toString());
		}
		return String.join(" ", palavras);
	}

	private static String cortar(String texto, int limite) {
		if (texto.codePointCount(0, texto.length()) <= limite) {
			return texto;
		}
		String corte = texto.substring(0, texto.offsetByCodePoints(0, limite - 1));
		return PythonTexto.rstrip(corte) + "…";
	}

	/**
	 * A última mensagem do cliente desta conversa como o painel mostra (sem o carimbo; mídia com o marcador), numa linha e com no
	 * máximo LIMITE_ULTIMA_MENSAGEM caracteres.
	 */
	public String ultimaDoCliente(long conversaId) {
		String conteudo = jdbc.sql("SELECT conteudo FROM mensagem WHERE conversa_id = ? AND papel = 'user' ORDER BY id DESC LIMIT 1")
				.param(conversaId).query(String.class).optional().orElse(null);
		if (conteudo == null) {
			return null;
		}
		var exibicao = ExibicaoDeMensagem.paraExibicao(conteudo, "user", false);
		String marcador = MARCADORES.get(exibicao.tipo());
		String texto = umaLinha(exibicao.texto());
		texto = marcador != null ? PythonTexto.strip(marcador + " " + texto) : texto;
		return texto.isEmpty() ? null : cortar(texto, LIMITE_ULTIMA_MENSAGEM);
	}

	/** O aviso à equipe, só com dados desta conversa. Com {@code aguardandoMin}, é um realerta. Null se a conversa não tem estado. */
	public String textoDoAviso(long conversaId, Integer aguardandoMin) {
		record Linha(String jid, String nome, String numeroApelido, String instancia, String motivo, boolean comNicho) {
		}
		Linha linha = jdbc.sql("SELECT c.jid, c.apelido AS nome, n.apelido AS numero_apelido, n.instancia, a.motivo_transferencia, "
				+ "EXISTS (SELECT 1 FROM atendimento_config cfg WHERE cfg.numero_id = n.id AND cfg.nicho IS NOT NULL) AS com_nicho "
				+ "FROM atendimento_conversa a JOIN conversa c ON c.id = a.conversa_id JOIN numero n ON n.id = c.numero_id "
				+ "WHERE a.conversa_id = ?").param(conversaId)
				.query((rs, i) -> new Linha(rs.getString("jid"), rs.getString("nome"), rs.getString("numero_apelido"),
						rs.getString("instancia"), rs.getString("motivo_transferencia"), rs.getBoolean("com_nicho")))
				.optional().orElse(null);
		if (linha == null) {
			return null;
		}
		String nome = umaLinha(linha.nome());
		String telefone = formatarTelefone(linha.jid());
		String cliente;
		if (!nome.isEmpty() && telefone != null) {
			cliente = nome + " (" + telefone + ")";
		}
		else {
			cliente = !nome.isEmpty() ? nome : telefone != null ? telefone : "(sem telefone)";
		}
		var linhas = new ArrayList<String>();
		if (aguardandoMin != null) {
			linhas.add("⏰ Ainda aguardando (há " + aguardandoMin + " min)");
		}
		String numero = linha.numeroApelido() != null && !linha.numeroApelido().isEmpty() ? linha.numeroApelido() : linha.instancia();
		linhas.add("🔔 Cliente aguardando atendimento");
		linhas.add("Número: " + umaLinha(numero));
		linhas.add("Cliente: " + cliente);
		linhas.add("Motivo: " + motivoDaConversa(conversaId, linha.motivo()));
		// VP (D13): o resumo do pré-agendamento, só nome, procedimento e horário (D12.2)
		// só o desta transferência (a referência vem do evento dela), nunca o mais recente da conversa
		var resumo = ProximoPasso.MOTIVO.equals(linha.motivo()) ? resumoDaTransferenciaAtual(conversaId) : null;
		if (resumo != null) {
			linhas.add("📅 Quer marcar: " + umaLinha(resumo.procedimento()));
			linhas.add("Nome: " + umaLinha(resumo.nome()));
			linhas.add("Prefere: " + umaLinha(resumo.preferenciaHorario()));
		}
		// D12 (VE): num número com nicho, nenhum aviso ao grupo leva o que a pessoa escreveu (o motivo livre da IA pode vir de qualquer jeito); nos
		// outros, só a pergunta de saúde e o pré-agendamento ficam só com o rótulo
		boolean semUltima = linha.comNicho() || MOTIVOS_SEM_ULTIMA_MENSAGEM.contains(normalizarMotivo(linha.motivo()));
		String ultima = semUltima ? null : ultimaDoCliente(conversaId);
		if (ultima != null) {
			linhas.add("Última mensagem: \"" + ultima + "\"");
		}
		return String.join("\n", linhas);
	}

	private ProximosPassos.@Nullable Resumo resumoDaTransferenciaAtual(long conversaId) {
		String json = jdbc.sql("SELECT dados_json FROM atendimento_evento WHERE conversa_id = ? AND tipo = 'estado_alterado' AND para = 'humano' "
				+ "ORDER BY id DESC LIMIT 1").param(conversaId).query(String.class).optional().orElse(null);
		if (json == null || json.isEmpty()) {
			return null;
		}
		if (JsonDoPythonLido.ler(json) instanceof Map<?, ?> dados && dados.get(ProximoPasso.CAMPO) instanceof Map<?, ?> ref
				&& ref.get("id") instanceof Number id) {
			return proximosPassos.daConversa(conversaId, id.longValue());
		}
		return null;
	}

	private boolean aindaAguardando(long conversaId, String desde) {
		EstadoDaConversa.LinhaDeEstado atual = estado.linha(conversaId);
		return atual != null && "humano".equals(atual.estado()) && atual.aguardandoHumanoDesde() != null
				&& (desde == null || atual.aguardandoHumanoDesde().equals(desde));
	}

	/**
	 * Avisa a equipe no grupo interno do número. Quem chama <b>não</b> segura o lock de nenhuma conversa. Sem grupo configurado,
	 * nada (o painel já mostra a fila). Nunca lança: falha da Evolution, instância fora do grupo etc. viram log. True se o aviso
	 * saiu.
	 */
	public boolean avisar(long conversaId, Integer aguardandoMin, String desde) {
		try {
			return avisarSemProteger(conversaId, aguardandoMin, desde);
		}
		catch (java.util.concurrent.CancellationException cancelado) {
			// como o CancelledError do Python: não é falha, propaga sem log
			throw cancelado;
		}
		catch (Exception erro) {
			if (erro.getCause() instanceof InterruptedException || Thread.currentThread().isInterrupted()) {
				Thread.currentThread().interrupt();
				throw new java.util.concurrent.CancellationException("interrompido");
			}
			log.error("Atendimento: falha ao avisar a equipe sobre a conversa {}", conversaId, erro);
			return false;
		}
	}

	private boolean avisarSemProteger(long conversaId, Integer aguardandoMin, String desde) {
		Long numeroId = jdbc.sql("SELECT numero_id FROM conversa WHERE id = ?").param(conversaId).query(Long.class).optional()
				.orElse(null);
		if (numeroId == null) {
			return false;
		}
		String grupo = configs.config(numeroId).grupoInternoJid();
		if (grupo == null || grupo.isEmpty()) {
			return false;
		}
		Numero numero = numeros.achar(numeroId).orElse(null);
		if (numero == null || !numero.ativo()) {
			log.info("Atendimento: número {} desativado: equipe não avisada sobre a conversa {}", numeroId, conversaId);
			return false;
		}
		var canal = canais.doNumero(new NumeroDoCanal(numero.id(), numero.instancia(), numero.telefone(), numero.botLid(),
				numero.ativo(), numero.status()));
		Envio envio = locks.comLock(numero.id(), grupo, () -> {
			// Relido já com o lock do grupo: o atendente pode ter respondido enquanto outro aviso saía
			if (!aindaAguardando(conversaId, desde)) {
				return null;
			}
			String texto = textoDoAviso(conversaId, aguardandoMin);
			if (texto == null) {
				return null;
			}
			return travas.comTrava(grupo, numero.id(), texto, () -> {
				recadoNoCanal.falamos(numero.id(), grupo);
				return canal.enviarTexto(grupo, texto, null);
			});
		});
		if (envio == null) {
			return false;
		}
		if (!envio.ok()) {
			log.error("Atendimento: o aviso à equipe sobre a conversa {} não saiu (a instância {} está no grupo interno?)",
					conversaId, numero.instancia());
			return false;
		}
		log.info("Atendimento: equipe avisada no grupo interno do número {} sobre a conversa {}{}", numero.instancia(), conversaId,
				aguardandoMin != null ? " (realerta)" : "");
		return true;
	}
}
