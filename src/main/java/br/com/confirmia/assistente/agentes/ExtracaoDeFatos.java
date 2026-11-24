package br.com.confirmia.assistente.agentes;

import java.time.Clock;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Conditional;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.conversas.RepositorioDeConversas;
import br.com.confirmia.assistente.conversas.RepositorioDoHistorico;
import br.com.confirmia.assistente.conversas.RepositorioDoHistorico.Mensagem;
import br.com.confirmia.assistente.custos.RegistroDeUso;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.config.SoNoPerfil;
import br.com.confirmia.assistente.base.whatsapp.Jids;
import br.com.confirmia.assistente.ia.ClienteAnthropic;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * A extração de fatos pelo Haiku (agentes.py:539-636): roda depois da resposta, fora do lock, nunca derruba nada. Os fatos só
 * são gravados se a conversa continua a mesma (mesmo id e {@code criada_em}, última mensagem do bloco igual).
 */
@Component
@Conditional(SoNoPerfil.Pessoal.class)
public class ExtracaoDeFatos {

	static final String MODELO_MEMORIA = "claude-haiku-4-5";
	private static final int LIMITE_DE_FATOS = 100;
	private static final Logger log = LoggerFactory.getLogger(ExtracaoDeFatos.class);
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final String PROMPT_EXTRACAO = """
			Você extrai fatos para a memória de longo prazo de um assistente no WhatsApp.

			Abaixo estão o perfil, os fatos já guardados e um trecho recente da conversa.
			Liste APENAS fatos novos e duráveis %s (quem são, trabalho, projetos,
			pessoas próximas, preferências, rotinas) que apareçam no trecho e ainda não estejam
			no perfil nem nos fatos guardados.%s

			Ignore o que é passageiro (o que estão fazendo agora, perguntas pontuais, o clima)
			e o que só o assistente disse sem confirmação.

			Hoje é %s. Converta datas relativas em absolutas ("semana que vem" vira a data),
			porque o fato será lido meses depois.

			Responda com um fato por linha, frases curtas em português, sem marcadores nem numeração.
			Se não houver nada novo, responda exatamente: NADA

			<perfil>
			%s
			</perfil>

			<fatos_guardados>
			%s
			</fatos_guardados>

			<conversa>
			%s
			</conversa>""";

	private final ClienteAnthropic cliente;
	private final RepositorioDeConversas conversas;
	private final RepositorioDoHistorico historico;
	private final SystemPromptDoAgente prompt;
	private final RegistroDeUso uso;
	private final Clock relogio;

	ExtracaoDeFatos(ClienteAnthropic cliente, RepositorioDeConversas conversas, RepositorioDoHistorico historico, SystemPromptDoAgente prompt,
			RegistroDeUso uso,
			Clock relogio) {
		this.cliente = cliente;
		this.conversas = conversas;
		this.historico = historico;
		this.prompt = prompt;
		this.uso = uso;
		this.relogio = relogio;
	}

	/** O trecho como texto corrido para o Haiku, com quem falou em cada mensagem (agentes.py:539-550). */
	String trechoDaConversa(DadosDaConversa conversa, List<Mensagem> bloco) {
		// Em grupo, o nome de quem falou já está no começo de cada mensagem
		String apelido = Jids.limparNome(conversa.apelido() == null ? "" : conversa.apelido());
		String falante = conversa.grupo() ? "" : (apelido.isEmpty() ? "Usuário" : apelido) + ": ";
		// Toda mensagem entra recuada, inclusive a do assistente. O lstrip tira só o recuo da 1ª linha da resposta em grupo
		var linhas = new java.util.ArrayList<String>();
		for (Mensagem m : bloco) {
			String recuada = PythonTexto.recuarLinhas(m.conteudo());
			int i = 0;
			while (i < recuada.length() && PythonTexto.espaco(recuada.charAt(i))) {
				i++;
			}
			linhas.add((m.papel().equals("user") ? falante : "Assistente: ") + recuada.substring(i));
		}
		return String.join("\n", linhas);
	}

	static Long agenteDaConversa(DadosDaConversa conversa) {
		return "AGENTE".equals(conversa.destinoTipo()) ? conversa.destinoId() : null;
	}

	public void extrair(DadosDaConversa conversa, List<Mensagem> bloco) {
		// Roda depois da resposta: nunca pode derrubar nada
		try {
			long id = conversa.id();
			String jid = conversa.jid();
			String sobre = prompt.deQuem(conversa)[1];
			var existentes = conversas.fatos(id).stream().map(f -> (String) f.get("texto")).toList();
			String trecho = trechoDaConversa(conversa, bloco);
			String perfil = prompt.lerPerfil(id);
			String hoje = String.format("%02d/%02d/%04d", LocalDate.now(relogio).getDayOfMonth(),
					LocalDate.now(relogio).getMonthValue(), LocalDate.now(relogio).getYear());
			String pedido = PROMPT_EXTRACAO.formatted(sobre, conversa.grupo() ? "\nEm cada fato, diga de quem ele é." : "", hoje,
					perfil.isEmpty() ? "(vazio)" : perfil, existentes.isEmpty() ? "(nenhum)" : String.join("\n", existentes), trecho);
			JsonNode resposta = cliente.criar(corpo(pedido, 500));
			uso.registrar(id, jid, agenteDaConversa(conversa), MODELO_MEMORIA, "extracao", resposta.get("usage"));
			String texto = "";
			for (JsonNode b : resposta.get("content")) {
				if ("text".equals(b.path("type").asString(null)) && b.path("text").isString()) {
					texto = b.get("text").asString();
					break;
				}
			}
			// A conversa pode ter sido apagada enquanto o Haiku respondia: aí os fatos seriam de uma memória que não existe mais.
			// Recriada com o mesmo jid, ela tem outro id (nunca reusado)
			var atual = conversas.obter(id);
			Mensagem ultima = bloco.getLast();
			if (atual.isEmpty() || !Objects.equals(atual.get().get("criada_em"), conversa.criadaEm())
					|| !historico.mensagemContinua(id, ultima.id(), ultima.conteudo())) {
				log.info("Fatos de {} descartados: a conversa foi apagada enquanto eram extraídos", jid);
				return;
			}
			gravar(id, jid, texto);
		}
		catch (Exception falha) {
			log.error("Falha ao extrair fatos da conversa", falha);
		}
	}

	/** Relê antes de gravar (um ANOTAR ou ESQUECER pode ter mudado os fatos); a leitura e a gravação são uma transação só. */
	private void gravar(long id, String jid, String texto) {
		int[] resultado = conversas.emTransacao(() -> {
			Set<String> conhecidos = new HashSet<>();
			conversas.fatos(id).forEach(f -> conhecidos.add(((String) f.get("texto")).toLowerCase(Locale.ROOT)));
			int novos = 0;
			for (String linha : PythonTexto.linhas(texto)) {
				String fato = semMarcador(PythonTexto.strip(linha));
				if (!fato.isEmpty() && !fato.toUpperCase(Locale.ROOT).equals("NADA") && !conhecidos.contains(fato.toLowerCase(Locale.ROOT))) {
					conversas.adicionarFato(id, fato, "auto");
					conhecidos.add(fato.toLowerCase(Locale.ROOT));
					novos++;
				}
			}
			return new int[]{novos, conhecidos.size()};
		});
		if (resultado[0] > 0) {
			log.info("Memória de {}: {} fato(s) novo(s) extraído(s)", jid, resultado[0]);
		}
		if (resultado[1] > LIMITE_DE_FATOS) {
			log.warn("{} tem {} fatos (limite sugerido: {})", jid, resultado[1], LIMITE_DE_FATOS);
		}
	}

	/** {@code lstrip("-•*").strip()}. */
	private static String semMarcador(String linha) {
		int i = 0;
		while (i < linha.length() && "-•*".indexOf(linha.charAt(i)) >= 0) {
			i++;
		}
		return PythonTexto.strip(linha.substring(i));
	}

	/** O pedido da memória: sem system, sem ferramentas e sem output_config. */
	static ObjectNode corpo(String conteudo, int maxTokens) {
		ObjectNode corpo = JSON.createObjectNode();
		corpo.put("model", MODELO_MEMORIA);
		corpo.put("max_tokens", maxTokens);
		ObjectNode mensagem = corpo.putArray("messages").addObject();
		mensagem.put("role", "user");
		mensagem.put("content", conteudo);
		return corpo;
	}
}
