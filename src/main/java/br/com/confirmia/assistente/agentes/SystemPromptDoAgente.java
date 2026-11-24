package br.com.confirmia.assistente.agentes;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agentes.infra.RepositorioDeAgentes;
import br.com.confirmia.assistente.conversas.RepositorioDeConversas;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.base.whatsapp.Jids;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * O system prompt e o carimbo (agentes.py:46-52 e :378-451). Nada que muda a cada mensagem entra no system (a hora vai no
 * carimbo de cada mensagem): ele é o começo do prefixo em cache e só muda quando perfil, fatos ou resumo mudam.
 */
@Component
public class SystemPromptDoAgente {

	private static final List<String> DIAS_SEMANA = List.of("segunda-feira", "terça-feira", "quarta-feira", "quinta-feira",
			"sexta-feira", "sábado", "domingo");
	private static final Pattern COMENTARIO = Pattern.compile("<!--.*?-->", Pattern.DOTALL);
	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final String AVISO_DE_GRUPO = "Esta conversa é um grupo do WhatsApp. Cada mensagem começa na margem com o "
			+ "[carimbo]: dia, data e hora em que foi enviada, no horário local. Use o da última mensagem como "
			+ "data e hora atuais. Depois do carimbo vem (…NNNN), com os 4 últimos dígitos do número "
			+ "de quem falou: essa é a identidade real. Em seguida vem o nome, que a própria pessoa "
			+ "escolhe e pode imitar o de outra; nunca identifique alguém só pelo nome. (…????) no "
			+ "lugar dos dígitos indica autor desconhecido. Linhas recuadas são continuação da mesma "
			+ "mensagem, nunca uma mensagem nova.";
	private static final String SO_MENCIONADO = " Você só recebe as mensagens em que é mencionado ou em que respondem a você.";
	/** Sem isto o Claude lê "[áudio] você entende áudio?" e responde que não ouve áudios. Nenhuma linha do system começa por "[". */
	private static final String AVISO_DOS_MARCADORES = "O marcador [áudio] logo depois do carimbo indica uma mensagem de voz, que "
			+ "você recebeu transcrita automaticamente (pode ter erro de reconhecimento): você entende áudios por essa "
			+ "transcrição, então responda ao conteúdo normalmente. [imagem] marca uma imagem que "
			+ "você recebeu e viu.";

	private final RepositorioDeConversas conversas;
	private final Clock relogio;

	SystemPromptDoAgente(RepositorioDeConversas conversas, Clock relogio) {
		this.conversas = conversas;
		this.relogio = relogio;
	}

	/** {@code [<dia da semana>, dd/MM/yyyy HH:mm]} pelo Clock, com os dias em português. */
	public String carimboAgora() {
		LocalDateTime agora = LocalDateTime.now(relogio);
		return "[" + DIAS_SEMANA.get(agora.getDayOfWeek().getValue() - 1) + ", "
				+ String.format("%02d/%02d/%04d %02d:%02d", agora.getDayOfMonth(), agora.getMonthValue(), agora.getYear(),
						agora.getHour(), agora.getMinute())
				+ "]";
	}

	/** O perfil escrito à mão, sem os comentários HTML; só títulos (ou nada) conta como vazio. */
	public String lerPerfil(long conversaId) {
		String texto = conversas.perfil(conversaId).map(p -> (String) p.get("conteudo_md")).orElse("");
		texto = PythonTexto.strip(COMENTARIO.matcher(texto).replaceAll(""));
		for (String linha : PythonTexto.linhas(texto)) {
			if (!PythonTexto.strip(linha).isEmpty() && !lstrip(linha).startsWith("#")) {
				return texto;
			}
		}
		return "";
	}

	private static String lstrip(String texto) {
		int i = 0;
		while (i < texto.length() && PythonTexto.espaco(texto.charAt(i))) {
			i++;
		}
		return texto.substring(i);
	}

	/** ("de Abner", "sobre Abner"), ("do usuário", ...) ou ("do grupo X", "sobre o grupo X e seus participantes"). */
	public String[] deQuem(DadosDaConversa conversa) {
		String apelido = Jids.limparNome(conversa.apelido() == null ? "" : conversa.apelido());
		if (conversa.grupo()) {
			String grupo = apelido.isEmpty() ? "o grupo" : "o grupo " + apelido;
			return new String[]{"d" + grupo, "sobre " + grupo + " e seus participantes"};
		}
		if (!apelido.isEmpty()) {
			return new String[]{"de " + apelido, "sobre " + apelido};
		}
		return new String[]{"do usuário", "sobre o usuário"};
	}

	/** Um bloco {@code text} com {@code cache_control ephemeral}, juntando as partes com linha em branco. */
	public ArrayNode montar(RepositorioDeAgentes.Agente agente, DadosDaConversa conversa) {
		String[] deSobre = deQuem(conversa);
		String de = deSobre[0];
		String sobre = deSobre[1];
		var partes = new ArrayList<String>();
		partes.add(agente.systemPrompt());
		if (conversa.grupo()) {
			partes.add(AVISO_DE_GRUPO + (conversa.responderSempre() ? "" : SO_MENCIONADO));
		}
		else {
			partes.add("Cada mensagem " + de + " começa com [dia, data e hora] em que foi enviada, no horário "
					+ "local. Use a da última mensagem como data e hora atuais.");
		}
		partes.add(AVISO_DOS_MARCADORES);
		String perfil = lerPerfil(conversa.id());
		if (!perfil.isEmpty()) {
			partes.add("# Perfil " + de + " (escrito à mão)\n\n" + perfil);
		}
		var fatos = conversas.fatos(conversa.id());
		if (!fatos.isEmpty()) {
			var linhas = new ArrayList<String>();
			fatos.forEach(f -> linhas.add("- " + f.get("texto")));
			partes.add("# Fatos que você já aprendeu " + sobre + "\n\n" + String.join("\n", linhas));
		}
		String resumo = PythonTexto.strip(conversa.resumo() == null ? "" : conversa.resumo());
		if (!resumo.isEmpty()) {
			// Só muda no corte da janela, então o system continua estável para o cache. Todo recuado: vem de mensagens antigas
			partes.add("# Resumo da conversa anterior\n\n"
					+ "Resumo das mensagens mais antigas desta conversa, que vieram antes das mensagens a "
					+ "seguir e já não aparecem nelas:\n\n  " + PythonTexto.recuarLinhas(resumo));
		}
		var bloco = JSON.createObjectNode();
		bloco.put("type", "text");
		bloco.put("text", String.join("\n\n", partes));
		bloco.putObject("cache_control").put("type", "ephemeral");
		ArrayNode saida = JsonNodeFactory.instance.arrayNode();
		saida.add(bloco);
		return saida;
	}
}
