package br.com.confirmia.assistente.atendimento;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.canal.Canais;
import br.com.confirmia.assistente.base.whatsapp.Envio;
import br.com.confirmia.assistente.base.whatsapp.NumeroDoCanal;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.numeros.banco.Numero;
import br.com.confirmia.assistente.numeros.banco.RepositorioDeNumeros;
import br.com.confirmia.assistente.base.whatsapp.Jids;

/**
 * Comandos do atendente no chat com o próprio número (comandos.py, spec 06): {@code #ia <telefone>} devolve a conversa desse
 * telefone à IA, {@code #silenciar <telefone>} silencia. A resposta sai no próprio chat, pelo canal do número, e é registrada em
 * mensagem_enviada (o eco dela é ignorado).
 *
 * <p>
 * Chamado pelo processador já sob o lock (numero_id, jid do próprio número), só para {@code fromMe} cujo jid resolvido é o
 * telefone do número: comando vindo de qualquer outro chat nunca chega aqui.
 */
@Component
@NoPerfilAtendimento
public class ComandosDoAtendente {

	private static final Logger log = LoggerFactory.getLogger(ComandosDoAtendente.class);
	static final String AJUDA = "Comandos: #ia <telefone>, #silenciar <telefone>";
	static final String BLOQUEADO = "Contato bloqueado no painel: desbloqueie antes";
	static final String DDI_BRASIL = "55";

	private final EstadoDaConversa estado;
	private final BloqueiosDeContato bloqueios;
	private final Canais canais;
	private final RepositorioDeNumeros numeros;

	ComandosDoAtendente(EstadoDaConversa estado, BloqueiosDeContato bloqueios, Canais canais, RepositorioDeNumeros numeros) {
		this.estado = estado;
		this.bloqueios = bloqueios;
		this.canais = canais;
		this.numeros = numeros;
	}

	/** O {@code [0-9\s()+.\-]+} do Python, com o {@code \s} Unicode dele. */
	private static boolean caractereDeTelefone(char c) {
		return (c >= '0' && c <= '9') || c == '(' || c == ')' || c == '+' || c == '.' || c == '-' || PythonTexto.espaco(c);
	}

	/**
	 * Só os dígitos, com o DDI 55 quando vier sem DDI (DDD + número: 10 ou 11 dígitos). Com "+" no começo, o DDI é o que vier
	 * ("+1 415 555 0100" fica 14155550100). Null se não for um telefone.
	 */
	public static String normalizarTelefone(String texto) {
		if (texto == null || texto.isEmpty()) {
			return null;
		}
		var digitos = new StringBuilder();
		for (int i = 0; i < texto.length(); i++) {
			char c = texto.charAt(i);
			if (!caractereDeTelefone(c)) {
				return null;
			}
			if (c >= '0' && c <= '9') {
				digitos.append(c);
			}
		}
		// "(+1) 415...": o "+" vale como primeiro caractere significativo, depois de espaço e parênteses
		int inicio = 0;
		while (inicio < texto.length() && " \t\n()".indexOf(texto.charAt(inicio)) >= 0) {
			inicio++;
		}
		boolean comDdi = inicio < texto.length() && texto.charAt(inicio) == '+';
		String resultado = digitos.toString();
		if (!comDdi && (resultado.length() == 10 || resultado.length() == 11)) {
			resultado = DDI_BRASIL + resultado;
		}
		return resultado.length() >= 8 && resultado.length() <= 20 ? resultado : null;
	}

	/** O telefone e, para celular brasileiro, a forma com/sem o nono dígito: o jid de muitos celulares vem sem o 9 depois do DDD. */
	public List<String> formasDoTelefone(String telefone) {
		var formas = new ArrayList<String>();
		formas.add(telefone);
		if (telefone.startsWith(DDI_BRASIL) && telefone.length() == 13 && telefone.charAt(4) == '9') {
			formas.add(telefone.substring(0, 4) + telefone.substring(5));
		}
		else if (telefone.startsWith(DDI_BRASIL) && telefone.length() == 12) {
			formas.add(telefone.substring(0, 4) + "9" + telefone.substring(4));
		}
		return formas;
	}

	private ConversaDoModulo conversaDoTelefone(long numeroId, String telefone) {
		for (String forma : formasDoTelefone(telefone)) {
			ConversaDoModulo conversa = bloqueios.conversaDoAtendimento(numeroId, forma + "@s.whatsapp.net");
			if (conversa != null) {
				return conversa;
			}
		}
		return null;
	}

	/** O {@code \w} do Python sobre str: alfanumérico Unicode ou "_". */
	private static boolean letraDePalavra(int c) {
		if (c == '_') {
			return true;
		}
		return switch (Character.getType(c)) {
			case Character.UPPERCASE_LETTER, Character.LOWERCASE_LETTER, Character.TITLECASE_LETTER, Character.MODIFIER_LETTER,
					Character.OTHER_LETTER, Character.DECIMAL_DIGIT_NUMBER, Character.LETTER_NUMBER, Character.OTHER_NUMBER ->
				true;
			default -> false;
		};
	}

	/**
	 * A resposta ao comando (null = texto sem '#', ignorado). O {@code #(\w+)(?:\s+(.*))?} do Python com fullmatch: depois do nome
	 * só vale fim do texto ou espaço seguido de qualquer coisa.
	 */
	String executar(long numeroId, String instancia, String texto) {
		String limpo = PythonTexto.strip(texto == null ? "" : texto);
		if (!limpo.startsWith("#")) {
			return null;
		}
		int i = 1;
		while (i < limpo.length()) {
			int c = limpo.codePointAt(i);
			if (!letraDePalavra(c)) {
				break;
			}
			i += Character.charCount(c);
		}
		String nome = "";
		String argumento = "";
		if (i > 1) {
			if (i == limpo.length()) {
				nome = limpo.substring(1, i).toLowerCase(Locale.ROOT);
			}
			else if (PythonTexto.espaco(limpo.charAt(i))) {
				nome = limpo.substring(1, i).toLowerCase(Locale.ROOT);
				int j = i;
				while (j < limpo.length() && PythonTexto.espaco(limpo.charAt(j))) {
					j++;
				}
				argumento = limpo.substring(j);
			}
		}
		if (!nome.equals("ia") && !nome.equals("silenciar")) {
			return AJUDA;
		}
		String telefone = normalizarTelefone(PythonTexto.strip(argumento));
		if (telefone == null) {
			return AJUDA;
		}
		ConversaDoModulo conversa = conversaDoTelefone(numeroId, telefone);
		if (conversa == null) {
			return "Não achei conversa com " + telefone + " neste número";
		}
		String doJid = Jids.telefoneDoJid(conversa.jid());
		String nomeDoCliente = conversa.apelido() != null && !conversa.apelido().isEmpty() ? conversa.apelido()
				: doJid != null ? doJid : telefone;
		estado.garantirLinha(conversa);
		try {
			estado.mudarEstado(conversa.id(), nome.equals("ia") ? "ia" : "silenciada", "comando");
		}
		catch (EstadoDaConversa.EstadoRecusado recusado) {
			return BLOQUEADO;
		}
		log.info("Atendimento: comando #{} do atendente na conversa {} (número {})", nome, conversa.id(), instancia);
		return nome.equals("ia") ? "✅ IA reativada para " + nomeDoCliente : "🔇 IA silenciada para " + nomeDoCliente;
	}

	/**
	 * Executa e responde no próprio chat. Quem chama segura o lock (numero_id, jid_proprio): o canal grava mensagem_enviada antes
	 * de voltar, e o eco é reconhecido.
	 */
	public void tratar(long numeroId, String instancia, String jidProprio, String texto) {
		String resposta = executar(numeroId, instancia, texto);
		if (resposta == null) {
			return;
		}
		Numero numero = numeros.achar(numeroId).orElse(null);
		String nome = numero != null ? numero.instancia() : instancia;
		Envio envio;
		try {
			var doCanal = numero != null
					? new NumeroDoCanal(numero.id(), numero.instancia(), numero.telefone(), numero.botLid(), numero.ativo(),
							numero.status())
					: new NumeroDoCanal(numeroId, instancia, null, null, true, null);
			envio = canais.doNumero(doCanal).enviarTexto(jidProprio, resposta, null);
		}
		catch (Exception erro) {
			log.error("Atendimento: falha ao responder o comando no chat do número {}", nome, erro);
			return;
		}
		if (!envio.ok()) {
			log.error("Atendimento: a resposta ao comando no chat do número {} não foi enviada", nome);
		}
	}
}
