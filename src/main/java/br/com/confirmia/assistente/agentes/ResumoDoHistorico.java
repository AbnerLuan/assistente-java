package br.com.confirmia.assistente.agentes;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.conversas.RepositorioDeConversas;
import br.com.confirmia.assistente.conversas.RepositorioDoHistorico;
import br.com.confirmia.assistente.custos.RegistroDeUso;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.config.SoNoPerfil;
import br.com.confirmia.assistente.base.whatsapp.Jids;
import br.com.confirmia.assistente.ia.ClienteAnthropic;
import tools.jackson.databind.JsonNode;

/**
 * O resumo do que sai da janela (agentes.py:639-740): roda depois da resposta, fora do lock, um por conversa por vez. O resumo
 * gerado só vale se nada mudou durante a chamada do Haiku (LIMPAR, edição no painel, conversa apagada ou recriada, mensagem
 * trocada); senão é descartado.
 */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
public class ResumoDoHistorico {

	/** db.JANELA_MAX e db.JANELA_MIN: acima do máximo corta, deixando ~30 mensagens. */
	static final int JANELA_MAX = 60;
	static final int JANELA_MIN = 30;
	private static final Logger log = LoggerFactory.getLogger(ResumoDoHistorico.class);
	/** O que precisa estar igual para o resumo gerado ainda valer: resumo_versao pega a edição que regrava o mesmo texto. */
	private static final List<String> CAMPOS_DO_RESUMO = List.of("criada_em", "contexto_desde_id", "janela_desde_id", "resumo",
			"resumo_atualizado_em", "resumo_versao");

	private static final String PROMPT_RESUMO = """
			Você mantém o resumo de uma conversa de WhatsApp entre um assistente e %s.
			O resumo substitui as mensagens antigas, que saem do contexto: o assistente vai continuar a
			conversa lendo só ele e as mensagens mais recentes.

			Abaixo estão o resumo atual (do que saiu antes) e o trecho que está saindo agora. Escreva o
			resumo atualizado, juntando os dois.

			Guarde o que importa para continuar a conversa: assuntos tratados, decisões, combinados,
			pendências e perguntas em aberto, e o estado emocional quando for relevante.%s Seja objetivo
			e não invente nada que não esteja no resumo atual ou no trecho.

			Cada mensagem começa com [dia, data e hora] em que foi enviada. Use datas absolutas
			("em 03/10/2026", nunca "ontem" ou "semana que vem"), porque o resumo será lido dias depois.

			Responda só com o resumo, em português, em até 400 palavras, sem título.

			<resumo_atual>
			%s
			</resumo_atual>

			<trecho>
			%s
			</trecho>""";

	/** Um resumo por conversa (conversa.id) por vez: duas tarefas cortando a mesma janela gravariam por cima. */
	private final Set<Long> resumindo = ConcurrentHashMap.newKeySet();
	private final ClienteAnthropic cliente;
	private final RepositorioDeConversas conversas;
	private final RepositorioDoHistorico historico;
	private final ExtracaoDeFatos extracao;
	private final RegistroDeUso uso;

	ResumoDoHistorico(ClienteAnthropic cliente, RepositorioDeConversas conversas, RepositorioDoHistorico historico, ExtracaoDeFatos extracao,
			RegistroDeUso uso) {
		this.cliente = cliente;
		this.conversas = conversas;
		this.historico = historico;
		this.extracao = extracao;
		this.uso = uso;
	}

	/** Índice da primeira mensagem que fica na janela: deixa ~JANELA_MIN e começa por user. Null quando não corta. */
	public static Integer corteDaJanela(List<String> papeis) {
		if (papeis.size() <= JANELA_MAX) {
			return null;
		}
		int inicio = papeis.size() - JANELA_MIN;
		// Recua até um user (fica um pouco mais que JANELA_MIN); sem nenhum, avança
		for (int i = inicio; i > 0; i--) {
			if (papeis.get(i).equals("user")) {
				return i;
			}
		}
		for (int i = inicio + 1; i < papeis.size(); i++) {
			if (papeis.get(i).equals("user")) {
				return i;
			}
		}
		return null;
	}

	/** Se já há um resumo desta conversa em andamento (a decisão de agendar outro). */
	public boolean emAndamento(long conversaId) {
		return resumindo.contains(conversaId);
	}

	public void resumir(DadosDaConversa conversa) {
		// Roda depois da resposta: nunca pode derrubar nada
		long id = conversa.id();
		String jid = conversa.jid();
		if (!resumindo.add(id)) {
			return;
		}
		try {
			var antes = conversas.obter(id).orElse(null);
			// Toda a janela, sem o teto: depois de uma falha ela pode ter passado dele
			var linhas = historico.janela(id, -1);
			Integer corte = antes != null ? corteDaJanela(linhas.stream().map(m -> m.papel()).toList()) : null;
			if (corte == null) {
				return;
			}
			var saem = linhas.subList(0, corte);
			var dados = DadosDaConversa.de(antes);
			String apelido = Jids.limparNome(dados.apelido() == null ? "" : dados.apelido());
			String resumoAtual = PythonTexto.strip(dados.resumo() == null ? "" : dados.resumo());
			String quem = dados.grupo() ? PythonTexto.strip("os participantes do grupo " + apelido) : apelido.isEmpty() ? "o usuário" : apelido;
			String pedido = PROMPT_RESUMO.formatted(quem, dados.grupo() ? " Em grupo, diga quem disse o quê." : "",
					resumoAtual.isEmpty() ? "(vazio: é o primeiro resumo)" : resumoAtual, extracao.trechoDaConversa(dados, saem));
			JsonNode resposta = cliente.criar(ExtracaoDeFatos.corpo(pedido, 1500));
			uso.registrar(id, jid, ExtracaoDeFatos.agenteDaConversa(dados), ExtracaoDeFatos.MODELO_MEMORIA, "resumo",
					resposta.get("usage"));
			var texto = new StringBuilder();
			for (JsonNode b : resposta.get("content")) {
				if ("text".equals(b.path("type").asString(null)) && b.path("text").isString()) {
					texto.append(b.get("text").asString());
				}
			}
			String resumo = PythonTexto.strip(texto.toString());
			if (resumo.isEmpty()) {
				log.warn("Resumo de {} veio vazio: a janela fica como está", jid);
				return;
			}
			var ultimaQueSai = saem.getLast();
			boolean mudou = conversas.emTransacao(() -> {
				// Relê: um LIMPAR, uma edição do resumo no painel ou a conversa apagada enquanto o Haiku respondia tornam este resumo velho
				var depois = conversas.obter(id).orElse(null);
				boolean alterou = depois == null || mudaram(antes, depois)
						|| !historico.mensagemContinua(id, ultimaQueSai.id(), ultimaQueSai.conteudo());
				if (!alterou) {
					conversas.gravarResumo(id, resumo);
					historico.avancarJanela(id, ultimaQueSai.id());
				}
				return alterou;
			});
			if (mudou) {
				log.info("Resumo de {} descartado: a conversa mudou enquanto ele era gerado", jid);
			}
			else {
				log.info("Resumo de {} atualizado: {} mensagens saíram da janela", jid, saem.size());
			}
		}
		catch (Exception falha) {
			log.error("Falha ao resumir o histórico da conversa", falha);
		}
		finally {
			resumindo.remove(id);
		}
	}

	private static boolean mudaram(Map<String, Object> antes, Map<String, Object> depois) {
		return CAMPOS_DO_RESUMO.stream().anyMatch(c -> !Objects.equals(antes.get(c), depois.get(c)));
	}
}
