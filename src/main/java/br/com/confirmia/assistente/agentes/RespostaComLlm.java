package br.com.confirmia.assistente.agentes;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agentes.infra.RepositorioDeAgentes;
import br.com.confirmia.assistente.historico.ExibicaoDeMensagem;
import br.com.confirmia.assistente.conversas.RepositorioDeConversas;
import br.com.confirmia.assistente.conversas.RepositorioDoHistorico;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.config.SoNoPerfil;
import br.com.confirmia.assistente.canal.ContextoDaMensagem;
import br.com.confirmia.assistente.base.whatsapp.Entrada;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * O {@link CerebroDoAgente} real: o que o Python faz depois de decidir que a mensagem vai ao agente e de as recusas passarem
 * (agentes.responder do carimbo em diante, agentes.py:1060-1113). Monta o turno (janela + mensagem nova carimbada), chama o laço
 * dentro do "digitando…", envia a resposta sob o lock da conversa e, só se o envio deu certo, grava o par de mensagens e agenda
 * a memória automática para depois do lock.
 */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
public class RespostaComLlm implements CerebroDoAgente {

	private static final Logger log = LoggerFactory.getLogger(RespostaComLlm.class);
	private static final JsonMapper JSON = JsonMapper.builder().build();
	private static final int EXTRAIR_A_CADA = 10;
	private static final int BLOCO_EXTRACAO = 20;
	private static final String PROBLEMA = "Deu problema para gerar a resposta. Tenta de novo daqui a pouco.";
	/** db.TETO_JANELA: o teto do histórico que vai ao Claude. */
	private static final int TETO_DA_JANELA = BuscaNoHistorico.TETO_DA_JANELA;

	private final RepositorioDeConversas conversas;
	private final RepositorioDoHistorico historico;
	private final RepositorioDeAgentes agentes;
	private final SystemPromptDoAgente prompt;
	private final LacoDoAgente laco;
	private final ExtracaoDeFatos extracao;
	private final ResumoDoHistorico resumo;
	private final TarefasDepoisDaMensagem tarefas;

	RespostaComLlm(RepositorioDeConversas conversas, RepositorioDoHistorico historico, RepositorioDeAgentes agentes, SystemPromptDoAgente prompt,
			LacoDoAgente laco,
			ExtracaoDeFatos extracao, ResumoDoHistorico resumo, TarefasDepoisDaMensagem tarefas) {
		this.conversas = conversas;
		this.historico = historico;
		this.agentes = agentes;
		this.prompt = prompt;
		this.laco = laco;
		this.extracao = extracao;
		this.resumo = resumo;
		this.tarefas = tarefas;
	}

	@Override
	public void continuar(ContextoDaMensagem ctx, Entrada entrada, byte[] imagem) {
		var canal = ctx.canal();
		var doTratador = ctx.conversa();
		// A conversa como o Python a leu sob o lock: a linha inteira, relida agora (apelido, resumo, criada_em...)
		DadosDaConversa conversa = conversas.obter(doTratador.id()).map(DadosDaConversa::de)
				.orElseGet(() -> new DadosDaConversa(doTratador.id(), doTratador.jid(), doTratador.tipoJid(), null,
						doTratador.responderSempre(), null, null, doTratador.destinoTipo(), doTratador.destinoId()));
		long id = conversa.id();
		String jid = conversa.jid();
		var agente = conversa.destinoId() == null ? null : agentes.achar(conversa.destinoId()).orElse(null);
		if (agente == null || !agente.ativo()) {
			log.warn("Conversa {} aponta para o agente {}, inexistente ou inativo", jid,
					conversa.destinoId() == null ? "None" : conversa.destinoId());
			return;
		}
		boolean grupo = conversa.grupo();

		// O carimbo fica gravado no histórico: assim a mensagem é idêntica byte a byte na próxima chamada, e a conversa
		// anterior continua servindo do cache
		String carimbo = prompt.carimboAgora();
		String prefixo = EscritaDoHistorico.prefixoDoUsuario(entrada, grupo, carimbo);
		String textoUsuario = EscritaDoHistorico.conteudoDoUsuario(entrada, grupo, carimbo);

		// O que vai para o Claude nesta chamada, quando difere do texto que fica no histórico
		JsonNode conteudo = null;
		if ("imagem".equals(entrada.tipo())) {
			// No histórico fica só o marcador: reenviar a imagem a cada mensagem custaria caro
			conteudo = blocosDaImagem(entrada, imagem, prefixo);
		}

		// db.contexto fora do try: papel fora de user/assistant lança e nada é enviado (o tratador registra)
		List<JsonNode> mensagens = new ArrayList<>(contexto(id));
		ObjectNode nova = JSON.createObjectNode();
		nova.put("role", "user");
		if (conteudo != null) {
			nova.set("content", conteudo);
		}
		else {
			nova.put("content", textoUsuario);
		}
		mensagens.add(nova);

		String textoResposta;
		try (var digitando = canal.digitando(jid)) {
			textoResposta = laco.conversar(agente, conversa, mensagens, entrada.mensagemId());
		}
		catch (Exception falha) {
			log.error("Falha ao chamar a API da Anthropic", falha);
			canal.enviarTexto(jid, PROBLEMA, id);
			return;
		}

		// Pergunta e resposta entram juntas, e só se a resposta chegou ao WhatsApp: assim o histórico sempre alterna user/assistant
		// e começa por user
		if (canal.enviarTexto(jid, textoResposta, id).ok()) {
			conversas.emTransacao(() -> {
				historico.gravarMensagem(id, "user", textoUsuario, entrada.autorJid(), entrada.autorNome());
				historico.gravarMensagem(id, "assistant", EscritaDoHistorico.conteudoDoAssistente(textoResposta, grupo), null, null);
			});
			var bloco = historico.separarParaExtracao(id, EXTRAIR_A_CADA, BLOCO_EXTRACAO);
			boolean resumir = historico.tamanhoDaJanela(id) > ResumoDoHistorico.JANELA_MAX && !resumo.emAndamento(id);
			if (!bloco.isEmpty() || resumir) {
				// Roda depois desta mensagem, fora do lock: não atrasa nada. Extração e resumo em sequência
				tarefas.agendar(() -> {
					if (!bloco.isEmpty()) {
						extracao.extrair(conversa, bloco);
					}
					if (resumir) {
						resumo.resumir(conversa);
					}
				});
			}
		}
	}

	/** db.contexto: a janela no formato da API; papel fora de user/assistant lança (mandar à API daria erro). */
	private List<JsonNode> contexto(long conversaId) {
		var saida = new ArrayList<JsonNode>();
		for (var m : historico.janela(conversaId, TETO_DA_JANELA)) {
			if (!m.papel().equals("user") && !m.papel().equals("assistant")) {
				throw new IllegalArgumentException("Conversa " + conversaId + ": mensagem " + m.id() + " com papel "
						+ PythonTexto.repr(m.papel()) + ", fora de user/assistant");
			}
			ObjectNode item = JSON.createObjectNode();
			item.put("role", m.papel());
			item.put("content", m.conteudo());
			saida.add(item);
		}
		return saida;
	}

	/** A imagem em base64 padrão e o texto com a legenda escapada, sem o marcador [imagem]. */
	private static ArrayNode blocosDaImagem(Entrada entrada, byte[] imagem, String prefixo) {
		ArrayNode blocos = JSON.createArrayNode();
		ObjectNode figura = blocos.addObject();
		figura.put("type", "image");
		ObjectNode origem = figura.putObject("source");
		origem.put("type", "base64");
		origem.put("media_type", entrada.mimetype());
		origem.put("data", Base64.getEncoder().encodeToString(imagem));
		// Com a legenda escapada como texto digitado: uma legenda "[áudio] ..." não pode chegar como transcrição
		String legenda = ExibicaoDeMensagem.escaparDigitado(entrada.texto(), true);
		ObjectNode texto = blocos.addObject();
		texto.put("type", "text");
		texto.put("text", prefixo + " " + (legenda.isEmpty() ? "Mandei esta imagem sem legenda." : legenda));
		return blocos;
	}
}
