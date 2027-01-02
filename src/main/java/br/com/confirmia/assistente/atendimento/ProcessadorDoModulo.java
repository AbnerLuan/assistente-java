package br.com.confirmia.assistente.atendimento;

import java.util.HashSet;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.atendimento.agenda.EntradaDoGrupo;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.canal.CanalDoNumero;
import br.com.confirmia.assistente.canal.Canais;
import br.com.confirmia.assistente.canal.EnviosEmDuvida;
import br.com.confirmia.assistente.canal.NumeroDoCanal;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.numeros.banco.Lids;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import br.com.confirmia.assistente.base.whatsapp.Entrada;
import br.com.confirmia.assistente.base.whatsapp.Jids;
import br.com.confirmia.assistente.webhook.LeituraDoPayload;
import br.com.confirmia.assistente.webhook.MensagemRecebida;
import br.com.confirmia.assistente.webhook.OrigemDaMensagem;
import br.com.confirmia.assistente.webhook.ProcessadorDoAtendimento;
import br.com.confirmia.assistente.webhook.Transcritor;
import tools.jackson.databind.JsonNode;

/**
 * O {@code _processar_no_modulo} do roteamento.py (:646-720) mais a entrada do módulo (:535-609): conversa individual, do cliente ou
 * do atendente (fromMe sem registro em mensagem_enviada). A classificação do fromMe acontece sob o lock da conversa: quem envia
 * segura o mesmo lock até registrar o envio, então o eco nunca passa por atendente. Chamado pelo receptor já dentro da fila da
 * conversa (ordem de chegada, spec 08 D7). Só a resposta a um comando no chat consigo mesmo sai daqui (spec 06), sob o lock dele.
 * Nenhum texto de mensagem do cliente ou do atendente vai para o log.
 */
@Component("processadorDoAtendimento")
@NoPerfilAtendimento
public class ProcessadorDoModulo implements ProcessadorDoAtendimento, ComandoDoColaborador.EntradasDoModulo {

	private static final Logger log = LoggerFactory.getLogger(ProcessadorDoModulo.class);
	public static final int LIMITE_AUDIO_SEGUNDOS = 120;
	static final Set<String> TIPOS_DE_TEXTO = Set.of("conversation", "extendedTextMessage");
	/**
	 * Gravadas com o marcador [mídia] e a legenda, se houver, sem baixar nada. Qualquer outro tipo (protocolMessage de apagar/editar,
	 * reactionMessage, enquete...) é ignorado.
	 */
	static final Set<String> TIPOS_DE_MIDIA = Set.of("videoMessage", "ptvMessage", "documentMessage", "documentWithCaptionMessage",
			"stickerMessage", "contactMessage", "contactsArrayMessage", "locationMessage", "liveLocationMessage");
	static final Set<String> TIPOS_DO_MODULO;

	static {
		var todos = new HashSet<String>(TIPOS_DE_TEXTO);
		todos.add("imageMessage");
		todos.add("audioMessage");
		todos.addAll(TIPOS_DE_MIDIA);
		TIPOS_DO_MODULO = Set.copyOf(todos);
	}

	private final ModuloAtendimento modulo;
	private final ComandoDoColaborador colaborador;
	private final LocksDeConversa locks;
	private final RepositorioDeNumeros numeros;
	private final Canais canais;
	private final EnviosEmDuvida emDuvida;
	private final OrigemDaMensagem origem;
	private final Transcritor transcritor;
	private final JdbcClient jdbc;
	// Injeção por campo: o construtor segue o de antes (o store do ArchUnit guarda a assinatura dele) e a cola da agenda entra sem tocar nele
	@org.springframework.beans.factory.annotation.Autowired
	private EntradaDoGrupo grupos;

	ProcessadorDoModulo(ModuloAtendimento modulo, ComandoDoColaborador colaborador, LocksDeConversa locks,
			RepositorioDeNumeros numeros, Canais canais, EnviosEmDuvida emDuvida, OrigemDaMensagem origem, Transcritor transcritor,
			JdbcClient jdbc) {
		this.modulo = modulo;
		this.colaborador = colaborador;
		this.locks = locks;
		this.numeros = numeros;
		this.canais = canais;
		this.emDuvida = emDuvida;
		this.origem = origem;
		this.transcritor = transcritor;
		this.jdbc = jdbc;
	}

	@Override
	public void processar(MensagemRecebida m) {
		String jid = m.jid();
		if (jid.endsWith("@g.us")) {
			// O módulo ignora grupos (nem pendente vira), salvo o comando da equipe no grupo interno do número (AG7): uma conferência só, sem ler o texto além do prefixo
			grupos.tratar(m);
			return;
		}
		// O privado de quem comanda a agenda (AGD) nunca vira conversa de cliente
		if (grupos.tratarPrivado(m)) {
			return;
		}
		String tipo = m.tipo();
		if (!TIPOS_DO_MODULO.contains(tipo)) {
			String repr = PythonTexto.repr(tipo);
			log.debug("Mensagem {} do tipo {} ignorada no atendimento", m.waMsgId(), cortar(repr, 60));
			return;
		}
		String tipoDaMensagem = tipo;
		locks.comLock(m.numeroId(), jid, () -> {
			sobOLock(m, tipoDaMensagem);
			return null;
		});
	}

	/** O {@code %.60r}: no máximo 60 pontos de código. */
	private static String cortar(String texto, int limite) {
		return texto.codePointCount(0, texto.length()) <= limite ? texto : texto.substring(0, texto.offsetByCodePoints(0, limite));
	}

	private void sobOLock(MensagemRecebida m, String tipo) {
		Numero numero = numeros.achar(m.numeroId()).orElse(null);
		if (numero == null) {
			return;
		}
		JsonNode data = m.data();
		JsonNode key = m.key();
		String jid = m.jid();
		String waMsgId = m.waMsgId();
		boolean deMim = m.deMim();
		// Spec 27: o número de comandos nunca abre conversa, e o chat com ele, visto de outro número do bot (o celular
		// corporativo), também não
		if (modulo.numeroDeComandos(numero.id())) {
			if (!ContextoDoCliente.suspenso()) {
				// Cliente suspenso (spec F4, D14): o chat de comandos não responde (nada é enviado)
				colaborador.tratar(numero, m, tipo, this);
			}
			return;
		}
		if (modulo.jidEDoNumeroDeComandos(jid)) {
			log.debug("Mensagem {} no chat com o número de comandos (instância {}): ignorada", waMsgId, numero.instancia());
			return;
		}
		if (deMim) {
			if (waMsgId == null) {
				// Sem key.id não dá para conferir se é eco do bot
				log.warn("fromMe sem key.id na instância {}: ignorado", numero.instancia());
				return;
			}
			if (foiEnviadaPeloBot(numero.id(), waMsgId)) {
				log.debug("Eco do envio {} ignorado", waMsgId);
				return;
			}
			// Envio que deu timeout ou voltou sem key.id: o eco chega sem registro, pelo texto
			if (emDuvida.ecoEmDuvida(numero.id(), jid, m.textoSimples())) {
				log.info("Eco de um envio sem confirmação da Evolution ({}) ignorado", waMsgId);
				return;
			}
		}
		else if (origem.deOutroNumeroDoBot(waMsgId, key)
				|| origem.ecoDeEnvioEmCurso(numero.id(), numero.telefone(), numero.botLid(), jid, data)) {
			log.info("Mensagem {} de outro número do bot na instância {}: ignorada", waMsgId, numero.instancia());
			return;
		}
		Set<String> ids = idsDoNumero(numero);
		Set<String> doTelefone = new HashSet<>();
		ids.stream().filter(i -> i.endsWith("@s.whatsapp.net")).forEach(doTelefone::add);
		if (deMim && doTelefone.isEmpty()) {
			// Sem o telefone do próprio número não dá para descartar o chat consigo mesmo: falha fechada, o fromMe não vira
			// mensagem do atendente nem muda o estado
			log.warn("fromMe na instância {} sem o telefone do número (Evolution indisponível?): ignorado", numero.instancia());
			return;
		}
		String identidade = Jids.identidade(jid);
		if (identidade != null && ids.contains(identidade)) {
			// Chat consigo mesmo: só o texto do próprio número, no chat do telefone dele (o jid já vem resolvido do @lid), é
			// comando do atendente (spec 06). Nunca vira conversa
			if (deMim && doTelefone.contains(identidade) && !ContextoDoCliente.suspenso()) {
				if (confirmacaoJaEnviada(m.numeroId(), waMsgId)) {
					log.warn("Comando {} no chat do número {} reprocessado: a confirmação já saiu, nada a refazer", waMsgId, m.instancia());
					return;
				}
				modulo.comandoConsigoMesmo(numero, jid, m.textoSimples());
			}
			return;
		}
		ConversaDoModulo conversa = modulo.conversaPorJid(numero.id(), jid);
		if (conversa != null) {
			if (!conversa.autorizada()) {
				log.info("Ignorada: conversa {} não autorizada", conversa.id());
				return;
			}
			if (!"MODULO".equals(conversa.destinoTipo())) {
				log.warn("Conversa {} sem destino válido neste perfil ({})", conversa.id(),
						conversa.destinoTipo() == null ? "None" : PythonTexto.repr(conversa.destinoTipo()));
				return;
			}
		}
		Entrada entrada = entradaDoModulo(numero, data, key, jid, ids, deMim);
		if (entrada == null) {
			return;
		}
		if (conversa == null) {
			// O pushName do fromMe é o do próprio atendente: a conversa que ele abre nasce sem apelido
			String apelido = deMim || entrada.autorNome().isEmpty() ? null : entrada.autorNome();
			conversa = modulo.abrirConversa(numero, jid, apelido);
		}
		// tratar_no_modulo (roteamento.py:232-238, D8): só o módulo atendimento existe neste perfil
		if (!EstadoDaConversa.NOME.equals(conversa.destinoModulo())) {
			log.warn("Conversa {} aponta para o módulo {}, que não está registrado neste perfil", conversa.id(),
					conversa.destinoModulo() == null ? "None" : PythonTexto.repr(conversa.destinoModulo()));
			return;
		}
		modulo.tratar(conversa, numero, entrada);
	}

	/**
	 * Reprocesso do webhook (spec F3, D17, garantia 6): a confirmação de um comando consigo mesmo sai sem conversa (conversa_id nulo) depois de o
	 * comando ser executado, e a garantia 8 grava a mensagem_enviada antes de soltar o lock. Num evento já tentado antes, uma dessas depois da
	 * chegada dele quer dizer que o comando e a confirmação já saíram: não repete (a troca de estado é idempotente, mas o WhatsApp não).
	 */
	private boolean confirmacaoJaEnviada(long numeroId, String waMsgId) {
		if (waMsgId == null) {
			return false;
		}
		return jdbc.sql("SELECT EXISTS (SELECT 1 FROM webhook_evento e JOIN mensagem_enviada m ON m.numero_id = e.numero_id "
				+ "WHERE e.numero_id = ? AND e.wa_msg_id = ? AND e.tentativas > 1 AND m.conversa_id IS NULL AND m.enviada_em >= e.recebido_em)")
				.params(numeroId, waMsgId).query(Boolean.class).single();
	}

	private boolean foiEnviadaPeloBot(long numeroId, String waMsgId) {
		return jdbc.sql("SELECT 1 FROM mensagem_enviada WHERE numero_id = ? AND wa_msg_id = ?").params(numeroId, waMsgId)
				.query(Integer.class).optional().isPresent();
	}

	private CanalDoNumero canalDo(Numero numero) {
		return canais.doNumero(new NumeroDoCanal(numero.id(), numero.instancia(), numero.telefone(), numero.botLid(), numero.ativo(),
				numero.status()));
	}

	/**
	 * Telefone e LID deste número (forma de canal.identidade). Sem o telefone gravado, pergunta à Evolution (só leitura; o canal
	 * grava o que descobrir), como o fluxo do assistente faz.
	 */
	@Override
	public Set<String> idsDoNumero(Numero numero) {
		String telefone = numero.telefone() == null ? "" : numero.telefone().replaceAll("[^0-9]", "");
		var ids = new HashSet<String>();
		if (!telefone.isEmpty()) {
			ids.add(Jids.identidade(telefone + "@s.whatsapp.net"));
		}
		ids.add(Jids.identidade(Lids.normalizarLid(numero.botLid())));
		if (telefone.isEmpty()) {
			for (String id : canalDo(numero).idsDoBot()) {
				ids.add(Jids.identidade(id));
			}
		}
		ids.remove(null);
		return ids;
	}

	private static String legenda(JsonNode message, String tipo) {
		JsonNode corpo = LeituraDoPayload.objeto(message.get(tipo));
		if (tipo.equals("documentWithCaptionMessage")) {
			corpo = LeituraDoPayload.objeto(LeituraDoPayload.objeto(corpo.get("message")).get("documentMessage"));
		}
		return LeituraDoPayload.primeiroVerdadeiroComoTexto(corpo.get("caption"));
	}

	/**
	 * A mensagem individual como o módulo a recebe, ou null se não há o que registrar. O áudio é baixado e transcrito aqui; a imagem
	 * e as outras mídias, nunca baixadas. Nada é enviado: o aviso de áudio que o assistente manda ao contato não existe aqui (o
	 * áudio fica "não transcrito").
	 */
	@Override
	public Entrada entradaDoModulo(Numero numero, JsonNode data, JsonNode key, String jid, Set<String> ids, boolean deMim) {
		JsonNode message = LeituraDoPayload.objeto(data.get("message"));
		String tipo = LeituraDoPayload.texto(data.get("messageType")) == null ? "" : LeituraDoPayload.texto(data.get("messageType"));
		String autorJid;
		String autorNome;
		if (deMim) {
			// Quem escreveu é o próprio número: o jid dele, quando conhecido
			autorJid = ids.stream().filter(i -> i.endsWith("@s.whatsapp.net")).sorted().findFirst().orElse("");
			autorNome = "";
		}
		else {
			String pushName = LeituraDoPayload.texto(data.get("pushName"));
			autorJid = jid;
			autorNome = Jids.limparNome(pushName == null ? "" : pushName);
		}
		String mensagemId = LeituraDoPayload.texto(key.get("id")) == null ? "" : LeituraDoPayload.texto(key.get("id"));
		if (TIPOS_DE_TEXTO.contains(tipo)) {
			String texto = PythonTexto.strip(LeituraDoPayload.textoSimples(data));
			return texto.isEmpty() ? null : nova(data, jid, autorJid, autorNome, "texto", texto, mensagemId, key, null, deMim);
		}
		if (tipo.equals("imageMessage")) {
			JsonNode imagem = LeituraDoPayload.objeto(message.get("imageMessage"));
			JsonNode tipoDoArquivo = imagem.get("mimetype");
			String mimetype = LeituraDoPayload.verdadeiro(tipoDoArquivo)
					? tipoDoArquivo.isString() ? tipoDoArquivo.asString() : tipoDoArquivo.toString() : "image/jpeg";
			return nova(data, jid, autorJid, autorNome, "imagem", PythonTexto.strip(legenda(message, tipo)), mensagemId, key,
					mimetype.split(";", -1)[0], deMim);
		}
		if (tipo.equals("audioMessage")) {
			String texto = "";
			JsonNode segundos = LeituraDoPayload.objeto(message.get("audioMessage")).get("seconds");
			// Sem duração ou longo demais: não transcreve (o limite segura a CPU do Whisper)
			boolean duracaoOk = segundos != null && segundos.isNumber();
			// Cliente suspenso (spec F4, D14): sem baixar nem transcrever (custo zero); o áudio fica gravado como "não transcrito"
			if (duracaoOk && 0 <= segundos.doubleValue() && segundos.doubleValue() <= LIMITE_AUDIO_SEGUNDOS && !ContextoDoCliente.suspenso()) {
				try {
					byte[] audio = canalDo(numero).baixarMidia(key);
					// Vazio: o canal recusou (instância do outro perfil); o transcritor nem é chamado
					String transcricao = audio.length > 0 ? transcritor.transcrever(audio) : "";
					texto = transcricao == null ? "" : PythonTexto.strip(transcricao);
				}
				catch (Exception erro) {
					log.error("Falha ao baixar ou transcrever o áudio da instância {}", numero.instancia(), erro);
				}
			}
			return nova(data, jid, autorJid, autorNome, "audio", texto, mensagemId, key, null, deMim);
		}
		if (TIPOS_DE_MIDIA.contains(tipo)) {
			return nova(data, jid, autorJid, autorNome, "midia", PythonTexto.strip(legenda(message, tipo)), mensagemId, key, null, deMim);
		}
		return null;
	}

	private static Entrada nova(JsonNode data, String jid, String autorJid, String autorNome, String tipo, String texto, String mensagemId,
			JsonNode key, String mimetype, boolean deMim) {
		return new Entrada(jid, "individual", autorJid, autorNome, tipo, texto, mensagemId, timestamp(data), key, mimetype, deMim);
	}

	/** {@code isinstance(x, int)} do Python (bool incluso): o messageTimestamp como inteiro do JSON, Boolean ou null. */
	private static Object timestamp(JsonNode data) {
		JsonNode no = data.get("messageTimestamp");
		if (no == null) {
			return null;
		}
		if (no.isBoolean()) {
			return no.asBoolean();
		}
		if (no.isIntegralNumber()) {
			return no.canConvertToLong() ? (Object) no.longValue() : no.bigIntegerValue();
		}
		return null;
	}
}
