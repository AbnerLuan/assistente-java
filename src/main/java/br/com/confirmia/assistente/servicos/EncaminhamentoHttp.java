package br.com.confirmia.assistente.servicos;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.io.entity.ByteArrayEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agentes.EscritaDoHistorico;
import br.com.confirmia.assistente.agentes.SystemPromptDoAgente;
import br.com.confirmia.assistente.agentes.TarefasDepoisDaMensagem;
import br.com.confirmia.assistente.conversas.RepositorioDoHistorico;
import br.com.confirmia.assistente.base.json.JsonLoads;
import br.com.confirmia.assistente.base.concorrencia.LocksDeConversa;
import br.com.confirmia.assistente.base.tempo.PrazoTotal;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.rede.RedeSegura;
import br.com.confirmia.assistente.base.config.SoNoPerfil;
import br.com.confirmia.assistente.base.http.ClienteHttp;
import br.com.confirmia.assistente.base.http.NomesDeExcecaoHttpx;
import br.com.confirmia.assistente.canal.ContextoDaMensagem;
import br.com.confirmia.assistente.servicos.infra.RepositorioDeServicos;
import br.com.confirmia.assistente.webhook.EncaminhamentoAoServico;
import br.com.confirmia.assistente.base.whatsapp.Entrada;
import jakarta.annotation.PreDestroy;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * O destino SERVICO (D11, roteamento.encaminhar_para_servico e postar_no_servico, :122-179): o POST ao serviço do cliente roda em
 * {@link TarefasDepoisDaMensagem}, fora do lock da conversa; só o envio do {@code reply} volta a segurá-lo. Pela rede segura
 * da spec 05, sem redirecionamento, sem retry e com prazo total de 10 s. Nem a URL, nem os cabeçalhos, nem o corpo vão para o
 * log (os cabeçalhos costumam ter segredo): só o nome do tipo do erro, sem traceback.
 */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
class EncaminhamentoHttp implements EncaminhamentoAoServico {

	private static final Logger log = LoggerFactory.getLogger(EncaminhamentoHttp.class);
	private static final Duration PRAZO = Duration.ofSeconds(10);
	private static final JsonMapper JSON = JsonMapper.builder().build();
	/**
	 * Teto da resposta do serviço. O Python não tem limite (o httpx lê tudo); aqui, o mesmo teto do {@code TestadorDeServico}
	 * (4000 pontos de código a 4 bytes, mais folga) protege a memória: corpo acima dele é falha.
	 */
	static final int LIMITE_DO_CORPO = 16 * 4000 + 8;

	/** {@code raise_for_status}: qualquer status fora de 2xx é falha (o redirecionamento não é seguido). */
	private static final class StatusInvalido extends RuntimeException {

		StatusInvalido() {
			super("status fora de 2xx");
		}
	}

	/** Resposta acima do teto: falha, sem ler o resto. */
	private static final class CorpoGrandeDemais extends RuntimeException {

		CorpoGrandeDemais() {
			super("corpo da resposta acima do teto");
		}
	}

	private final RepositorioDeServicos servicos;
	private final RepositorioDoHistorico conversas;
	private final TarefasDepoisDaMensagem tarefas;
	private final SystemPromptDoAgente prompt;
	private final RedeSegura redeSegura;
	private final LocksDeConversa locks;
	// Os tempos por etapa ficam acima dos 10 s: quem vence é sempre o prazo total
	private final CloseableHttpClient http = ClienteHttp.criar(PRAZO.plusSeconds(2), 1000);

	EncaminhamentoHttp(RepositorioDeServicos servicos, RepositorioDoHistorico conversas, TarefasDepoisDaMensagem tarefas,
			SystemPromptDoAgente prompt, RedeSegura redeSegura, LocksDeConversa locks) {
		this.servicos = servicos;
		this.conversas = conversas;
		this.tarefas = tarefas;
		this.prompt = prompt;
		this.redeSegura = redeSegura;
		this.locks = locks;
	}

	@PreDestroy
	void fechar() throws IOException {
		http.close();
	}

	@Override
	public void encaminhar(ContextoDaMensagem ctx, Entrada entrada) {
		var conversa = ctx.conversa();
		var servico = conversa.destinoId() == null ? null : servicos.achar(conversa.destinoId()).orElse(null);
		if (servico == null || !servico.ativo()) {
			log.warn("Conversa {} aponta para o serviço {}, inexistente ou inativo", conversa.jid(),
					conversa.destinoId() == null ? "None" : conversa.destinoId());
			return;
		}
		// Em outra tarefa, depois desta mensagem: o lock da conversa não fica preso esperando o serviço
		tarefas.agendar(() -> postar(servico, conversa.id(), ctx, entrada));
	}

	private void postar(RepositorioDeServicos.Servico servico, long conversaId, ContextoDaMensagem ctx, Entrada entrada) {
		String jid = entrada.jid();
		boolean grupo = "grupo".equals(entrada.tipoJid());
		JsonNode resposta;
		try {
			// Mesmo formato do destino AGENTE: se o destino mudar, o histórico continua seguro
			conversas.gravarMensagem(conversaId, "user", EscritaDoHistorico.conteudoDoUsuario(entrada, grupo, prompt.carimboAgora()),
					entrada.autorJid(), entrada.autorNome());
			Map<String, String> headers = lerHeaders(servico.headersJson());
			var recusa = redeSegura.conferirPedido(servico.webhookUrl(), servico.permiteRedeInterna());
			if (recusa.isPresent()) {
				// Só o motivo: nada da URL nem dos cabeçalhos
				log.warn("Serviço {} recusado para {}: {}", PythonTexto.repr(servico.nome()), jid,
						recusa.get().name().toLowerCase(java.util.Locale.ROOT));
				return;
			}
			resposta = chamar(servico.webhookUrl(), headers, entrada);
		}
		catch (Exception falha) {
			// Sem traceback: o do cliente HTTP pode trazer os headers, que costumam ter segredo
			String tipo = falha instanceof StatusInvalido ? "HTTPStatusError"
					: falha instanceof CorpoGrandeDemais ? "CorpoGrandeDemais" : NomesDeExcecaoHttpx.de(falha);
			log.warn("Serviço {} falhou para {}: {}", PythonTexto.repr(servico.nome()), jid, tipo);
			return;
		}
		if (resposta == null) {
			return; // sem JSON: o serviço só recebeu, não tem nada para responder
		}
		JsonNode reply = resposta.isObject() ? resposta.get("reply") : null;
		if (reply == null || !reply.isString() || PythonTexto.strip(reply.asString()).isEmpty()) {
			return;
		}
		String texto = reply.asString();
		try {
			// Sob o lock: o eco desta resposta só é avaliado depois do registro do envio
			locks.comLock(ctx.numero().id(), jid, () -> {
				if (ctx.canal().enviarTexto(jid, texto, conversaId).ok()) {
					conversas.gravarMensagem(conversaId, "assistant", EscritaDoHistorico.conteudoDoAssistente(texto, grupo), null,
							null);
				}
				return null;
			});
		}
		catch (Exception falha) {
			log.error("Falha ao repassar a resposta do serviço {}", PythonTexto.repr(servico.nome()), falha);
		}
	}

	/** {@code json.loads(headers_json or "{}")}: objeto de texto, ou null (sem cabeçalho extra); o resto é falha. */
	private static Map<String, String> lerHeaders(String bruto) {
		JsonNode no = JsonLoads.ler(bruto == null || bruto.isEmpty() ? "{}" : bruto);
		if (no.isNull()) {
			return Map.of();
		}
		if (!no.isObject()) {
			throw new ClassCastException("headers do serviço não é um objeto");
		}
		var saida = new LinkedHashMap<String, String>();
		for (String nome : no.propertyNames()) {
			JsonNode valor = no.get(nome);
			if (!valor.isString()) {
				throw new ClassCastException("valor de header que não é texto");
			}
			saida.put(nome, valor.asString());
		}
		return saida;
	}

	/** O POST; devolve o JSON da resposta, ou null se o corpo não for JSON. */
	private JsonNode chamar(String url, Map<String, String> headers, Entrada entrada) throws Exception {
		var pedido = new HttpPost(URI.create(url));
		pedido.setEntity(new ByteArrayEntity(JSON.writeValueAsBytes(entrada.paraServico()), ContentType.create("application/json")));
		headers.forEach(pedido::setHeader);
		byte[] corpo = PrazoTotal.executar(PRAZO, () -> executar(pedido), pedido::abort);
		try {
			return JsonLoads.ler(corpo);
		}
		catch (RuntimeException naoEJson) {
			return null;
		}
	}

	private byte[] executar(HttpPost pedido) throws IOException {
		try (var resposta = http.executeOpen(null, pedido, null)) {
			byte[] corpo = new byte[0];
			if (resposta.getEntity() != null) {
				try (var conteudo = resposta.getEntity().getContent()) {
					corpo = conteudo.readNBytes(LIMITE_DO_CORPO + 1);
				}
				if (corpo.length > LIMITE_DO_CORPO) {
					throw new CorpoGrandeDemais();
				}
			}
			if (resposta.getCode() < 200 || resposta.getCode() >= 300) {
				throw new StatusInvalido();
			}
			return corpo;
		}
	}
}
