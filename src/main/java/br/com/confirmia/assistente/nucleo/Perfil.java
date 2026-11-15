package br.com.confirmia.assistente.nucleo;

import java.util.Locale;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * O perfil da instalação (perfil.py): PESSOAL (padrão) ou ATENDIMENTO. Valida na subida o perfil, as variáveis
 * CENTRAL_* (proibidas no ATENDIMENTO, mesmo vazias) e a EVOLUTION_INSTANCE do outro perfil. A Evolution é
 * compartilhada: o ATENDIMENTO só opera instâncias atend-* e o PESSOAL nunca as opera.
 */
@Component
public class Perfil {

	public static final String PESSOAL = "PESSOAL";
	public static final String ATENDIMENTO = "ATENDIMENTO";
	public static final String PREFIXO_INSTANCIA_ATENDIMENTO = "atend-";

	private final String nome;

	Perfil(@Value("${assistente.perfil:PESSOAL}") String perfil, @Value("${assistente.evolution-instance:}") String instancia,
			Environment ambiente) {
		// Variável ausente vale PESSOAL (o padrão do placeholder); vazia ou em branco é desconhecida, como no Python
		String valor = perfil == null ? PESSOAL : perfil.strip();
		if (!valor.equals(PESSOAL) && !valor.equals(ATENDIMENTO)) {
			throw new IllegalStateException("PERFIL='" + valor + "' desconhecido: use PESSOAL ou ATENDIMENTO");
		}
		boolean atendimento = valor.equals(ATENDIMENTO);
		if (atendimento) {
			conferirSemCentral(ambiente);
		}
		String inst = instancia == null ? "" : instancia.strip();
		if (!inst.isEmpty() && inst.startsWith(PREFIXO_INSTANCIA_ATENDIMENTO) != atendimento) {
			if (atendimento) {
				throw new IllegalStateException("PERFIL=ATENDIMENTO com EVOLUTION_INSTANCE='" + inst
						+ "': no atendimento a instância começa por '" + PREFIXO_INSTANCIA_ATENDIMENTO
						+ "' (ou deixe a variável vazia); a sem prefixo é do assistente pessoal");
			}
			throw new IllegalStateException("PERFIL=PESSOAL com EVOLUTION_INSTANCE='" + inst + "': instâncias "
					+ PREFIXO_INSTANCIA_ATENDIMENTO + "* são do atendimento; use a instância do assistente pessoal");
		}
		this.nome = valor;
	}

	/** Só os nomes vão para a mensagem: o valor de um CENTRAL_TOKEN é segredo. */
	private static void conferirSemCentral(Environment ambiente) {
		if (!(ambiente instanceof ConfigurableEnvironment configuravel)) {
			return;
		}
		var centrais = configuravel.getSystemEnvironment().keySet().stream()
			.filter(n -> n.toUpperCase(Locale.ROOT).startsWith("CENTRAL_"))
			.sorted()
			.collect(Collectors.joining(", "));
		if (!centrais.isEmpty()) {
			throw new IllegalStateException("PERFIL=ATENDIMENTO não pode ter variáveis da Central no ambiente: tire "
					+ centrais + " do .env (e do ambiente do container) e suba de novo");
		}
	}

	public String nome() {
		return nome;
	}

	public boolean atendimento() {
		return nome.equals(ATENDIMENTO);
	}

	/** A instância pertence a esta instalação? Atendimento só opera atend-*; o pessoal, nunca. */
	public boolean daInstancia(String instancia) {
		return instancia.startsWith(PREFIXO_INSTANCIA_ATENDIMENTO) == atendimento();
	}
}
