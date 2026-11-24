package br.com.confirmia.assistente.atendimento.sugestoes;

import java.time.Clock;
import java.time.format.DateTimeFormatter;

import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.erro.ErroInternoDoPython;
import br.com.confirmia.assistente.base.tempo.FromIsoFormat;
import br.com.confirmia.assistente.base.tempo.IsoDoPython;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.texto.PythonTexto;

/** {@code _desde} (rotas.py:736-746): data ou data e hora ISO, comparável com as datas do banco (hora local do Clock, D4). */
@Component
@NoPerfilAtendimento
class DesdeDaSugestao {

	private static final DateTimeFormatter SEGUNDOS = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");

	private final Clock relogio;

	DesdeDaSugestao(Clock relogio) {
		this.relogio = relogio;
	}

	/** Vazio ou só espaços é sem filtro (null); inválido é 422 com texto; com fuso converte para a zona do Clock e tira o fuso. */
	String converter(String valor) {
		if (valor == null || PythonTexto.strip(valor).isEmpty()) {
			return null;
		}
		FromIsoFormat.Momento momento;
		try {
			momento = IsoDoPython.momento(PythonTexto.strip(valor));
		}
		catch (IllegalArgumentException invalido) {
			throw new ErroHttp(422, "desde deve ser uma data AAAA-MM-DD ou data e hora ISO");
		}
		try {
			return FromIsoFormat.noFuso(momento, relogio.getZone()).format(SEGUNDOS);
		}
		catch (ArithmeticException fora) {
			throw new ErroInternoDoPython("date value out of range");
		}
	}
}
