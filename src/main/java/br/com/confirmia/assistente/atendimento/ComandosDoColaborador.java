package br.com.confirmia.assistente.atendimento;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Semaphore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.base.cliente.LinhaSemCliente;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.atendimento.ContratoDaResposta.Resultado;
import br.com.confirmia.assistente.canal.CanalDoNumero;
import br.com.confirmia.assistente.canal.Canais;
import br.com.confirmia.assistente.canal.Envio;
import br.com.confirmia.assistente.canal.NumeroDoCanal;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.concorrencia.TravasDeEnvio;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import br.com.confirmia.assistente.base.whatsapp.Entrada;
import br.com.confirmia.assistente.base.whatsapp.Jids;
import br.com.confirmia.assistente.webhook.LeituraDoPayload;
import br.com.confirmia.assistente.webhook.MensagemRecebida;
import tools.jackson.databind.JsonNode;

/**
 * Os comandos do colaborador (spec 27, tarefas.py e roteamento.py:612-643): o colaborador manda um pedido de tarefa, em texto ou áudio, ao
 * número com papel 'comandos'; o bot repassa ao gateway da empresa ({@code RECEBER_COMANDO_COLABORADOR}) e responde ao colaborador o texto
 * do retorno. Nenhum modelo do nosso lado.
 *
 * <ul>
 * <li>Remetentes aceitos: o telefone de cada número com papel 'atendimento', ativo e com telefone ('corporativo') e a lista de autorizados
 * da config do número de comandos ('autorizado'), com e sem o nono dígito.
 * <li>O chat com o número de comandos não é conversa (garantia 3): tudo do comando fica em {@code atendimento_comando}, lido só por
 * {@code id} ou {@code (numero_id, wa_msg_id)}, sem o texto.
 * <li>Idempotência (garantia 7): {@code UNIQUE (numero_id, wa_msg_id)} com ON CONFLICT DO NOTHING (só quem inseriu segue), um idPedido por
 * comando gravado antes do POST e a resposta reservada antes do envio ({@code resposta = 'enviando'}): no máximo uma por comando.
 * <li>Envio (garantia 9): pelo canal do número de comandos, sob a trava de envio do destino e o lock (numero_id, jid do remetente); o
 * canal grava {@code mensagem_enviada} antes de soltar. A espera pelo gateway roda numa thread virtual própria, sem lock.
 * <li>Log por comando só com id, idPedido, instância e desfecho: nunca telefone, nome ou texto (garantia 5).
 * </ul>
 */
@Component
@NoPerfilAtendimento
public class ComandosDoColaborador implements ComandoDoColaborador, RecuperacaoDosComandos, SmartLifecycle {

	private static final Logger log = LoggerFactory.getLogger(ComandosDoColaborador.class);

	static final String FALHA = "Não consegui confirmar a tarefa agora. Confira na sua lista ou tente de novo.";
	static final String NAO_LIBERADO = "Seu número não está liberado para criar tarefas. Fale com o administrador.";
	static final String SO_TEXTO_AUDIO = "Por enquanto só entendo texto e áudio.";
	static final String AUDIO_VAZIO = "Não consegui entender o áudio. Tente de novo ou mande por texto.";
	static final String LONGA = "Mensagem longa demais. Mande o pedido com até 4.000 caracteres.";
	static final String LIMITE = "Você mandou muitos pedidos seguidos. Tente de novo daqui a pouco.";
	static final String INDISPONIVEL = "A criação de tarefas pelo WhatsApp não está disponível agora.";

	static final int LIMITE_TEXTO = 4000;
	static final int LIMITE_POR_HORA = 30;
	static final int MAX_EM_ESPERA = 20;
	/** Na subida, o comando interrompido recebe FALHA se foi criado há menos que isto (>=, em minutos). */
	static final int RECUPERAR_ATE_MIN = 60;

	public static final String CORPORATIVO = "corporativo";
	public static final String AUTORIZADO = "autorizado";
	private static final Set<String> TIPOS = Set.of("texto", "audio", "imagem", "midia");

	/** O desfecho e as mensagens fixas ao colaborador. */
	record Fixa(String desfecho, String mensagem) {
	}

	/** O desfecho e o que enviar. */
	record Decisao(String desfecho, List<String> mensagens) {
	}

	private final JdbcClient jdbc;
	private final TransactionTemplate transacao;
	private final Clock relogio;
	private final ConfigDoAtendimento configs;
	private final ComandosDoAtendente comandos;
	private final RepositorioDeNumeros numeros;
	private final Canais canais;
	private final TravasDeEnvio travas;
	private final LocksDeConversa locks;
	private final EmpresaDoAtendimento empresa;

	/** As threads dos comandos à espera do gateway (o desligamento as cancela) e os comandos abertos por este processo. */
	private final Set<Thread> tarefas = new HashSet<>();
	private final Set<Long> desteProcesso = new HashSet<>();
	private final Object registro = new Object();
	private final Semaphore vagas = new Semaphore(MAX_EM_ESPERA);
	private volatile boolean rodando;

	ComandosDoColaborador(JdbcClient jdbc, TransactionTemplate transacao, Clock relogio, ConfigDoAtendimento configs,
			ComandosDoAtendente comandos, RepositorioDeNumeros numeros, Canais canais, TravasDeEnvio travas, LocksDeConversa locks,
			EmpresaDoAtendimento empresa) {
		this.jdbc = jdbc;
		this.transacao = transacao;
		this.relogio = relogio;
		this.configs = configs;
		this.comandos = comandos;
		this.numeros = numeros;
		this.canais = canais;
		this.travas = travas;
		this.locks = locks;
		this.empresa = empresa;
	}

	// --- Quem pode mandar comando ---

	private static String digitos(String telefone) {
		return telefone == null ? "" : telefone.replaceAll("[^0-9]", "");
	}

	private Set<String> formas(String telefone) {
		return telefone == null || telefone.isEmpty() ? Set.of() : new HashSet<>(comandos.formasDoTelefone(telefone));
	}

	private static boolean cruzam(Set<String> a, Set<String> b) {
		for (String x : a) {
			if (b.contains(x)) {
				return true;
			}
		}
		return false;
	}

	/** 'corporativo', 'autorizado' ou null (desconhecido). Só leitura. */
	public String origemDoRemetente(String telefone) {
		Set<String> formas = formas(digitos(telefone));
		if (formas.isEmpty()) {
			return null;
		}
		List<String> corporativos = jdbc.sql("SELECT n.telefone FROM numero n LEFT JOIN atendimento_config c ON c.numero_id = n.id "
				+ "WHERE n.ativo AND n.telefone IS NOT NULL AND coalesce(c.papel, 'atendimento') = 'atendimento'")
				.query(String.class).list();
		for (String corporativo : corporativos) {
			if (cruzam(formas, formas(digitos(corporativo)))) {
				return CORPORATIVO;
			}
		}
		Long numeroId = configs.numeroDeComandosId();
		if (numeroId != null) {
			for (String autorizado : configs.comandosAutorizados(configs.config(numeroId))) {
				if (cruzam(formas, formas(autorizado))) {
					return AUTORIZADO;
				}
			}
		}
		return null;
	}

	// --- A entrada: o roteamento (roteamento.py:612-643) ---

	/**
	 * Número de comandos, sob o lock (numero_id, jid). Só o que o colaborador digitou vira comando: fromMe (o eco da resposta, o próprio
	 * aparelho) e o envio automático de outro número do bot nunca. O autor ser outro número do bot não basta para ignorar: o celular
	 * corporativo é um deles. O remetente desconhecido sai antes de baixar ou transcrever qualquer coisa, sem linha no banco e com um log
	 * sem telefone, nome nem texto.
	 */
	@Override
	public void tratar(Numero numero, MensagemRecebida m, String tipo, EntradasDoModulo entradas) {
		if (m.deMim()) {
			return;
		}
		String waMsgId = m.waMsgId();
		if (waMsgId == null) {
			log.warn("Mensagem sem key.id no número de comandos (instância {}): ignorada", numero.instancia());
			return;
		}
		if (enviadaPorAlgumNumero(waMsgId) || ecoDeEnvioEmCurso(numero, m)) {
			log.info("Mensagem {} enviada por outro número do bot ao número de comandos (instância {}): ignorada", waMsgId, numero.instancia());
			return;
		}
		String jid = m.jid();
		String telefone = Jids.telefoneDoJid(jid);
		if (telefone == null || origemDoRemetente(telefone) == null) {
			log.info("Comando ignorado na instância {}: remetente_desconhecido", numero.instancia());
			return;
		}
		if (numero.telefone() == null || numero.telefone().isEmpty()) {
			// O numeroComandos do envelope: sem o telefone gravado, pergunta à Evolution (o canal grava)
			try {
				entradas.idsDoNumero(numero);
			}
			catch (CancellationException cancelada) {
				throw cancelada;
			}
			catch (Exception erro) {
				log.warn("Número de comandos (instância {}) sem telefone conhecido ({})", numero.instancia(), erro.getClass().getSimpleName());
			}
		}
		// Só aqui o áudio é baixado e transcrito; imagem e outras mídias, nunca
		JsonNode data = m.data();
		Entrada entrada = entradas.entradaDoModulo(numero, data, m.key(), jid, Set.of(), false);
		if (entrada == null) {
			return;
		}
		comandoDoColaborador(numero, jid, entrada, tipo);
	}

	private boolean enviadaPorAlgumNumero(String waMsgId) {
		return jdbc.sql("SELECT 1 FROM mensagem_enviada WHERE wa_msg_id = ? LIMIT 1").param(waMsgId).query(Integer.class).optional()
				.isPresent();
	}

	private boolean ecoDeEnvioEmCurso(Numero numero, MensagemRecebida m) {
		String texto = m.textoSimples();
		if (texto.isEmpty()) {
			return false;
		}
		Set<String> destinos = new HashSet<>();
		String telefone = digitos(numero.telefone());
		if (!telefone.isEmpty()) {
			destinos.add(Jids.identidade(telefone + "@s.whatsapp.net"));
		}
		destinos.add(Jids.identidade(br.com.confirmia.assistente.numeros.banco.Lids.normalizarLid(numero.botLid())));
		destinos.remove(null);
		for (var curso : travas.emCurso()) {
			if (curso.numeroId() != numero.id() && curso.texto().equals(texto)
					&& (destinos.contains(curso.jid()) || destinos.contains(Jids.identidade(curso.jid())))) {
				return true;
			}
		}
		return false;
	}

	// --- O comando ---

	private Map<String, Object> comando(long comandoId) {
		return jdbc.sql("SELECT * FROM atendimento_comando WHERE id = ?").param(comandoId).query(LinhaSemCliente::comoListOfRows).list().stream().findFirst()
				.orElse(null);
	}

	private String agora() {
		return Tempo.agora(relogio);
	}

	private void concluir(long comandoId, String desfecho) {
		jdbc.sql("UPDATE atendimento_comando SET desfecho = coalesce(?, desfecho), concluido_em = coalesce(concluido_em, ?) WHERE id = ?")
				.params(desfecho, agora(), comandoId).update();
	}

	/**
	 * Quem chama segura o lock (numero_id, jid) do comando. Reserva a resposta (no máximo uma por comando) e envia os textos em sequência
	 * pelo canal do número de comandos, lido de novo do banco. Sem textos, a resposta fica 'nenhuma'. Conclui o comando.
	 */
	void responder(Map<String, Object> comando, List<String> textos) {
		long comandoId = ((Number) comando.get("id")).longValue();
		if (textos.isEmpty()) {
			gravarRespostaEConcluir(comandoId, "nenhuma", true);
			return;
		}
		int reservou = jdbc.sql("UPDATE atendimento_comando SET resposta = 'enviando' WHERE id = ? AND resposta IS NULL").param(comandoId)
				.update();
		if (reservou == 0) {
			log.info("Atendimento: comando {} já tinha resposta: nada enviado de novo", comandoId);
			concluir(comandoId, null);
			return;
		}
		String resposta = "falhou";
		long numeroId = ((Number) comando.get("numero_id")).longValue();
		String jid = (String) comando.get("jid");
		Numero numero = numeros.achar(numeroId).orElse(null);
		if (numero == null) {
			log.warn("Atendimento: comando {} sem o número de comandos (excluído?): resposta não enviada", comandoId);
		}
		else {
			try {
				CanalDoNumero canal = canais.doNumero(new NumeroDoCanal(numero.id(), numero.instancia(), numero.telefone(), numero.botLid(),
						numero.ativo(), numero.status()));
				boolean todas = true;
				for (String texto : textos) {
					// A trava de envio do destino: o envio fica visível aos outros números até o registro
					Envio envio = travas.comTrava(jid, numeroId, texto, () -> canal.enviarTexto(jid, texto, null));
					if (!envio.ok()) {
						todas = false;
						break;
					}
				}
				if (todas) {
					resposta = "enviada";
				}
			}
			catch (CancellationException cancelada) {
				throw cancelada;
			}
			catch (Exception erro) {
				log.error("Atendimento: falha ao enviar a resposta do comando {} ({})", comandoId, erro.getClass().getSimpleName());
			}
			if (resposta.equals("falhou")) {
				log.error("Atendimento: a resposta do comando {} não foi enviada (instância {})", comandoId, numero.instancia());
			}
		}
		gravarRespostaEConcluir(comandoId, resposta, false);
	}

	/**
	 * A resposta e a conclusão do comando numa transação só: uma queda entre as duas deixaria o comando com resposta e sem
	 * {@code concluido_em}. {@code soSeVazia}: só grava se ninguém respondeu antes (o concluir vale de qualquer jeito). A transação
	 * abre depois do lock do comando e não envolve envio.
	 */
	void gravarRespostaEConcluir(long comandoId, String resposta, boolean soSeVazia) {
		transacao.executeWithoutResult(status -> {
			jdbc.sql("UPDATE atendimento_comando SET resposta = ? WHERE id = ?" + (soSeVazia ? " AND resposta IS NULL" : ""))
					.params(resposta, comandoId).update();
			concluir(comandoId, null);
		});
	}

	/** Os comandos do remetente na última hora (este incluso) e se algum já recebeu LIMITE. */
	record NaUltimaHora(long n, boolean avisado) {
	}

	NaUltimaHora naUltimaHora(long numeroId, String remetente, String momento) {
		String desde = Tempo.formatar(LocalDateTime.parse(momento).minusHours(1));
		var linha = jdbc.sql("SELECT count(*) AS n, coalesce(sum(CASE WHEN desfecho = 'limite' THEN 1 ELSE 0 END), 0) AS avisados FROM atendimento_comando "
				+ "WHERE numero_id = ? AND remetente = ? AND criado_em >= ?").params(numeroId, remetente, desde).query().singleRow();
		return new NaUltimaHora(((Number) linha.get("n")).longValue(), ((Number) linha.get("avisados")).longValue() > 0);
	}

	/** O desfecho e a mensagem fixa do que nem vai ao gateway (decisões 7 e 9), ou null. */
	Fixa fixa(Entrada entrada, String tipo) {
		if (!empresa.gatewayAtivo()) {
			return new Fixa("indisponivel", INDISPONIVEL);
		}
		if (tipo.equals("imagem") || tipo.equals("midia")) {
			return new Fixa("so_texto_audio", SO_TEXTO_AUDIO);
		}
		String texto = entrada.texto() == null ? "" : entrada.texto();
		if (tipo.equals("audio") && texto.isEmpty()) {
			return new Fixa("audio_vazio", AUDIO_VAZIO);
		}
		if (texto.codePointCount(0, texto.length()) > LIMITE_TEXTO) {
			return new Fixa("longa", LONGA);
		}
		return null;
	}

	/**
	 * Sob o lock (numero_id, jid) que o processador segura, já com o remetente aceito. Grava o comando (repetido: sai), responde já os
	 * casos fixos e, senão, cria a thread que fala com o gateway (fora do lock). Sem rede além do envio da mensagem fixa.
	 */
	void comandoDoColaborador(Numero numero, String jid, Entrada entrada, String tipoWhatsapp) {
		String remetente = Jids.telefoneDoJid(jid);
		String origem = origemDoRemetente(remetente);
		String waMsgId = entrada.mensagemId();
		String tipo = TIPOS.contains(entrada.tipo()) ? entrada.tipo() : null;
		if (origem == null || waMsgId == null || waMsgId.isEmpty() || tipo == null) {
			return;
		}
		String momento = agora();
		Long comandoId = transacao.execute(status -> {
			int inseriu = jdbc.sql("INSERT INTO atendimento_comando (numero_id, wa_msg_id, jid, remetente, origem, tipo, criado_em) "
					+ "VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT(numero_id, wa_msg_id) DO NOTHING")
					.params(numero.id(), waMsgId, jid, remetente, origem, tipo, momento).update();
			if (inseriu == 0) {
				return null;
			}
			return jdbc.sql("SELECT id FROM atendimento_comando WHERE numero_id = ? AND wa_msg_id = ?").params(numero.id(), waMsgId)
					.query(Long.class).single();
		});
		if (comandoId == null) {
			log.info("Atendimento: comando repetido na instância {}: ignorado", numero.instancia());
			return;
		}
		try {
			seguir(numero, entrada, tipo, comandoId, remetente, momento);
		}
		catch (CancellationException cancelada) {
			throw cancelada;
		}
		catch (Exception erro) {
			// A linha já existe: sem isto ela ficaria aberta, sem tarefa e sem resposta ao colaborador
			log.error("Atendimento: falha ao abrir o comando {} ({})", comandoId, erro.getClass().getSimpleName());
			falharSobLock(comandoId);
		}
	}

	/** Erro interno com o lock do comando já seguro: desfecho 'falha' (erro 'interno') e FALHA uma vez. Nunca lança (salvo o cancelamento). */
	private void falharSobLock(long comandoId) {
		try {
			jdbc.sql("UPDATE atendimento_comando SET desfecho = coalesce(desfecho, 'falha'), erro = coalesce(erro, 'interno') WHERE id = ?")
					.param(comandoId).update();
			Map<String, Object> comando = comando(comandoId);
			if (comando != null) {
				responder(comando, List.of(FALHA));
			}
		}
		catch (CancellationException cancelada) {
			throw cancelada;
		}
		catch (Exception erro) {
			log.error("Atendimento: falha ao concluir o comando {} ({})", comandoId, erro.getClass().getSimpleName());
		}
	}

	/** Depois do INSERT, ainda sob o lock: o limite, os casos fixos ou a thread do gateway. */
	private void seguir(Numero numero, Entrada entrada, String tipo, long comandoId, String remetente, String momento) {
		Map<String, Object> comando = comando(comandoId);
		Fixa fixa;
		NaUltimaHora hora = naUltimaHora(numero.id(), remetente, momento);
		if (hora.n() > LIMITE_POR_HORA) {
			if (hora.avisado()) {
				transacao.executeWithoutResult(status -> {
					concluir(comandoId, "limite_ignorado");
					jdbc.sql("UPDATE atendimento_comando SET resposta = 'nenhuma' WHERE id = ?").param(comandoId).update();
				});
				log.info("Atendimento: comando {} acima do limite por hora (instância {}): ignorado", comandoId, numero.instancia());
				return;
			}
			fixa = new Fixa("limite", LIMITE);
		}
		else {
			fixa = fixa(entrada, tipo);
		}
		if (fixa != null) {
			jdbc.sql("UPDATE atendimento_comando SET desfecho = ? WHERE id = ?").params(fixa.desfecho(), comandoId).update();
			log.info("Atendimento: comando {} na instância {}: {}", comandoId, numero.instancia(), fixa.desfecho());
			responder(comando, List.of(fixa.mensagem()));
			return;
		}
		String idPedido = UUID.randomUUID().toString();
		// Antes do POST: a empresa deduplica por ele, e um reinício nunca o reenvia
		jdbc.sql("UPDATE atendimento_comando SET id_pedido = ? WHERE id = ?").params(idPedido, comandoId).update();
		comando = comando(comandoId);
		Numero atual = numeros.achar(numero.id()).orElse(numero);
		Map<String, Object> envelope = EnvelopeDoComando.montar(comando, atual.telefone(), entrada.autorNome(), entrada.texto(),
				entrada.timestamp(), configs.config(numero.id()).fuso(), relogio);
		var thread = Thread.ofVirtual().name("comando-" + comandoId).unstarted(ContextoDoCliente.propagar(() -> processar(comandoId, envelope)));
		synchronized (registro) {
			tarefas.add(thread);
			desteProcesso.add(comandoId);
		}
		// Fora do lock: a thread só pega o lock da conversa para enviar a resposta
		thread.start();
	}

	private void terminouATarefa(Thread thread, long comandoId) {
		synchronized (registro) {
			tarefas.remove(thread);
			desteProcesso.remove(comandoId);
		}
	}

	/** O desfecho e as mensagens ao colaborador (decisões 4 e 5). */
	static Decisao decidir(Resultado resultado) {
		if (resultado.erro() == null && resultado.gatewayStatus() != null && ClienteDoGateway.SILENCIOSOS.containsKey(resultado.gatewayStatus())) {
			return new Decisao("nao_liberado", List.of(NAO_LIBERADO));
		}
		if (resultado.erro() != null || resultado.acao() == null) {
			return new Decisao("falha", List.of(FALHA));
		}
		if (resultado.acao().equals("responder")) {
			return new Decisao("responder", resultado.mensagens() == null ? List.of() : new ArrayList<>(resultado.mensagens()));
		}
		if (resultado.acao().equals("transferir")) {
			// Não se aplica a comando: só a mensagem dela, se veio válida
			String cliente = resultado.mensagemCliente();
			return new Decisao("transferir", cliente != null && !cliente.isEmpty() ? List.of(cliente) : List.of());
		}
		return new Decisao("nao_responder", List.of());
	}

	private void gravar(long comandoId, Resultado r, String desfecho) {
		jdbc.sql("UPDATE atendimento_comando SET desfecho = ?, erro = ?, http_status = ?, gateway_mensagem_id = ?, gateway_status = ?, "
				+ "aceito_em = ?, retorno_em = ? WHERE id = ?")
				.params(desfecho, r.erro(), r.httpStatus(), r.gatewayMensagemId(), r.gatewayStatus(), r.aceitoEm(), r.retornoEm(), comandoId)
				.update();
	}

	private void responderSobLock(long comandoId, List<String> textos) {
		Map<String, Object> comando = comando(comandoId);
		if (comando == null) {
			return; // o número foi excluído (ON DELETE CASCADE)
		}
		long numeroId = ((Number) comando.get("numero_id")).longValue();
		String jid = (String) comando.get("jid");
		locks.comLock(numeroId, jid, () -> {
			Map<String, Object> atual = comando(comandoId);
			responder(atual != null ? atual : comando, textos);
			return null;
		});
	}

	/**
	 * A espera do gateway (com vaga do semáforo, sem lock), o resultado gravado e a resposta sob o lock. Nunca lança para fora (só o
	 * cancelamento: a recuperação da próxima subida cuida).
	 */
	void processar(long comandoId, Map<String, Object> envelope) {
		Thread esta = Thread.currentThread();
		Object idPedido = envelope.get("idPedido");
		try {
			Resultado resultado;
			vagas.acquire();
			try {
				resultado = empresa.chamarComando(envelope);
			}
			finally {
				vagas.release();
			}
			Decisao decisao = decidir(resultado);
			gravar(comandoId, resultado, decisao.desfecho());
			log.info("Atendimento: comando {}, pedido {}: {}", comandoId, idPedido, decisao.desfecho());
			responderSobLock(comandoId, decisao.mensagens());
		}
		catch (InterruptedException | CancellationException cancelada) {
			// O desligamento: o comando fica em aberto e a próxima subida o conclui como 'interrompido'
			Thread.currentThread().interrupt();
		}
		catch (Exception erro) {
			log.error("Atendimento: falha no comando {}, pedido {} ({})", comandoId, idPedido, erro.getClass().getSimpleName());
			try {
				jdbc.sql("UPDATE atendimento_comando SET desfecho = coalesce(desfecho, 'falha'), erro = coalesce(erro, 'interno') WHERE id = ?")
						.param(comandoId).update();
				// A reserva garante: se a resposta já tinha saído (ou estava saindo), nada sai de novo
				responderSobLock(comandoId, List.of(FALHA));
			}
			catch (CancellationException cancelada) {
				Thread.currentThread().interrupt();
			}
			catch (Exception erro2) {
				log.error("Atendimento: falha ao concluir o comando {} ({})", comandoId, erro2.getClass().getSimpleName());
			}
		}
		finally {
			terminouATarefa(esta, comandoId);
		}
	}

	// --- Subida e desligamento ---

	/**
	 * Na subida: os comandos em aberto da execução anterior viram 'interrompido' (nunca reenviados ao gateway: a thread pode ter sido
	 * criada); os criados há menos de {@value #RECUPERAR_ATE_MIN} min e ainda sem resposta recebem FALHA (a reserva da resposta vale), os
	 * outros ficam sem. Os comandos deste processo não são tocados.
	 */
	@Override
	public void recuperar() {
		recuperarContando();
	}

	private void marcarInterrompido(long id) {
		jdbc.sql("UPDATE atendimento_comando SET desfecho = 'interrompido' WHERE id = ?").param(id).update();
	}

	int recuperarContando() {
		String recente = Tempo.formatar(LocalDateTime.parse(agora()).minusMinutes(RECUPERAR_ATE_MIN));
		Set<Long> meus;
		synchronized (registro) {
			meus = new HashSet<>(desteProcesso);
		}
		var abertos = new ArrayList<Map<String, Object>>();
		for (var c : jdbc.sql("SELECT id, criado_em FROM atendimento_comando WHERE concluido_em IS NULL").query().listOfRows()) {
			if (!meus.contains(((Number) c.get("id")).longValue())) {
				abertos.add(c);
			}
		}
		for (var c : abertos) {
			long id = ((Number) c.get("id")).longValue();
			if (((String) c.get("criado_em")).compareTo(recente) >= 0) {
				marcarInterrompido(id);
				try {
					responderSobLock(id, List.of(FALHA));
				}
				catch (CancellationException cancelada) {
					throw cancelada;
				}
				catch (Exception erro) {
					log.error("Atendimento: falha ao responder o comando interrompido {} ({})", id, erro.getClass().getSimpleName());
				}
			}
			else {
				transacao.executeWithoutResult(status -> {
					marcarInterrompido(id);
					gravarRespostaEConcluir(id, "nenhuma", true);
				});
			}
			concluir(id, null);
		}
		if (!abertos.isEmpty()) {
			log.warn("Atendimento: {} comando(s) interrompido(s) na última execução: não serão reenviados ao gateway", abertos.size());
		}
		return abertos.size();
	}

	/** No desligamento: as threads são canceladas (o comando fica em aberto e a próxima subida o conclui como 'interrompido'). */
	public void encerrar() {
		List<Thread> todas;
		synchronized (registro) {
			todas = new ArrayList<>(tarefas);
		}
		for (Thread t : todas) {
			t.interrupt();
		}
		for (Thread t : todas) {
			try {
				t.join(Duration.ofSeconds(30));
			}
			catch (InterruptedException interrompido) {
				Thread.currentThread().interrupt();
				return;
			}
		}
	}

	/** Quantos comandos estão à espera do gateway neste processo (teste). */
	int emEspera() {
		synchronized (registro) {
			return tarefas.size();
		}
	}

	@Override
	public void start() {
		rodando = true;
	}

	@Override
	public void stop() {
		rodando = false;
		encerrar();
	}

	@Override
	public boolean isRunning() {
		return rodando;
	}

	/** Menor que a do agendador: no desligamento o agendador para antes e este vem depois (main.py:178-182). */
	@Override
	public int getPhase() {
		return Integer.MAX_VALUE - 2200;
	}

	@Override
	public String toString() {
		return "ComandosDoColaborador";
	}
}
