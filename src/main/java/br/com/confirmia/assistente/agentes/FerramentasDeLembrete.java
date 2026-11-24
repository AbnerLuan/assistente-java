package br.com.confirmia.assistente.agentes;

import java.math.BigInteger;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.conversas.RepositorioDeConversas;
import br.com.confirmia.assistente.nucleo.ArgumentosDoPython;
import br.com.confirmia.assistente.nucleo.ArgumentosDoPython.Parametro;
import br.com.confirmia.assistente.nucleo.PythonInt;
import br.com.confirmia.assistente.nucleo.PythonStr;
import br.com.confirmia.assistente.base.texto.PythonTexto;
import br.com.confirmia.assistente.nucleo.Strptime;
import tools.jackson.databind.JsonNode;

/**
 * As ferramentas de lembrete do Claude (agentes.py:55-80), sempre presas à conversa da mensagem (garantia 3): o executor recebe
 * a conversa antes dos argumentos do modelo. As mensagens de erro são as do Python, que o modelo lê
 * ({@link ArgumentosDoPython}, {@link PythonInt}, {@link PythonStr}, {@link Strptime}).
 */
@Component
public class FerramentasDeLembrete {

	private static final DateTimeFormatter ISO_SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
	private static final DateTimeFormatter EXIBICAO = DateTimeFormatter.ofPattern("dd/MM/uuuu HH:mm");
	private static final BigInteger MAIOR_INTEIRO_DO_SQLITE = BigInteger.valueOf(Long.MAX_VALUE);
	private static final BigInteger MENOR_INTEIRO_DO_SQLITE = BigInteger.valueOf(Long.MIN_VALUE);

	private final RepositorioDeConversas conversas;
	private final Clock relogio;

	FerramentasDeLembrete(RepositorioDeConversas conversas, Clock relogio) {
		this.conversas = conversas;
		this.relogio = relogio;
	}

	public String criar(DadosDaConversa conversa, JsonNode entrada) {
		var args = ArgumentosDoPython.vincular("criar_lembrete", List.of(ArgumentosDoPython.obrigatorio("quando"),
				ArgumentosDoPython.obrigatorio("texto")), entrada);
		JsonNode quando = args.get("quando");
		if (!quando.isString()) {
			throw new IllegalArgumentException("strptime() argument 1 must be str, not " + nomeDoTipoNoStrptime(quando));
		}
		LocalDateTime momento = Strptime.analisar(quando.asString());
		if (!momento.isAfter(LocalDateTime.now(relogio))) {
			throw new IllegalArgumentException("Esse horário já passou.");
		}
		long id = conversas.criarLembrete(conversa.id(), textoDoLembrete(args.get("texto")), momento.format(ISO_SEGUNDOS));
		return "Lembrete " + id + " criado para " + momento.format(EXIBICAO) + ".";
	}

	public String listar(DadosDaConversa conversa, JsonNode entrada) {
		ArgumentosDoPython.vincular("listar_lembretes", List.of(), entrada);
		var lembretes = conversas.lembretesPendentes(conversa.id());
		if (lembretes.isEmpty()) {
			return "Nenhum lembrete pendente.";
		}
		return lembretes.stream().map(l -> l.id() + ": " + momentoDoBanco(l.dispararEm()).format(EXIBICAO) + " - " + l.texto())
				.collect(Collectors.joining("\n"));
	}

	public String cancelar(DadosDaConversa conversa, JsonNode entrada) {
		var args = ArgumentosDoPython.vincular("cancelar_lembrete", List.of(ArgumentosDoPython.obrigatorio("id")), entrada);
		JsonNode idDoModelo = args.get("id");
		BigInteger id = PythonInt.de(idDoModelo);
		if (id.compareTo(MAIOR_INTEIRO_DO_SQLITE) > 0 || id.compareTo(MENOR_INTEIRO_DO_SQLITE) < 0) {
			// O sqlite3 do Python não liga inteiro fora de 64 bits (OverflowError)
			throw new ArithmeticException("Python int too large to convert to SQLite INTEGER");
		}
		if (!conversas.cancelarLembrete(conversa.id(), id.longValue())) {
			throw new IllegalArgumentException("Não existe lembrete pendente com id " + PythonStr.de(idDoModelo) + ".");
		}
		return "Lembrete " + PythonStr.de(idDoModelo) + " cancelado.";
	}

	/** O {@code type(x).__name__} que o strptime cita ({@code None} em vez de {@code NoneType}). */
	private static String nomeDoTipoNoStrptime(JsonNode valor) {
		String tipo = ArgumentosDoPython.tipo(valor);
		return tipo.equals("NoneType") ? "None" : tipo;
	}

	/** O que o sqlite3 do Python faria ao ligar o {@code texto} que o modelo mandou. */
	private static String textoDoLembrete(JsonNode texto) {
		if (texto.isString()) {
			return texto.asString();
		}
		if (texto.isArray() || texto.isObject()) {
			throw new IllegalArgumentException("Error binding parameter 3: type " + PythonTexto.repr(ArgumentosDoPython.tipo(texto))
					+ " is not supported");
		}
		if (texto.isNull()) {
			throw new IllegalArgumentException("NOT NULL constraint failed: lembrete.texto");
		}
		if (texto.isBoolean()) {
			return texto.booleanValue() ? "1" : "0";
		}
		return PythonStr.de(texto);
	}

	/** {@code datetime.fromisoformat} do que o banco guardou. */
	private static LocalDateTime momentoDoBanco(String texto) {
		try {
			return LocalDateTime.parse(texto);
		}
		catch (DateTimeParseException invalido) {
			throw new IllegalArgumentException("Invalid isoformat string: " + PythonTexto.repr(texto));
		}
	}
}
