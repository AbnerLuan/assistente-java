package br.com.confirmia.assistente.atendimento.retomada;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * A retomada de um número como o cliente a vê (spec X lote 3, DXL3.4): só leitura. O estado, as tentativas configuradas e quantos clientes receberam e responderam nos
 * últimos 30 dias (todos os números do cliente: a contagem é do cliente inteiro). Nunca o texto das mensagens, a janela nem o telefone de ninguém. Quem edita é a equipe
 * ({@link RetomadaController}); o cliente não tem rota para gravar.
 */
@Component
@NoPerfilAtendimento
public class RetomadaParaOCliente {

	static final int DIAS_DA_CONTAGEM = 30;

	private final RepositorioDaRetomada repositorio;
	private final NumerosDasRetomadas numeros;
	private final PropriedadesDaRetomada propriedades;
	private final Clock relogio;

	RetomadaParaOCliente(RepositorioDaRetomada repositorio, NumerosDasRetomadas numeros, PropriedadesDaRetomada propriedades, Clock relogio) {
		this.repositorio = repositorio;
		this.numeros = numeros;
		this.propriedades = propriedades;
		this.relogio = relogio;
	}

	/** {@code null} com a chave da retomada desligada: a aba não aparece. */
	public @Nullable Map<String, Object> doNumero(long numeroId) {
		if (!propriedades.ativo()) {
			return null;
		}
		ConfigDaRetomada config = repositorio.config(numeroId);
		String estado = !config.ligada() ? "desligada" : config.pausadaPor() != null ? "pausada" : "ligada";
		var contagem = numeros.contar(TempoDaRetomada.antesDe(relogio, DIAS_DA_CONTAGEM), TempoDaRetomada.agora(relogio));
		var saida = new LinkedHashMap<String, Object>();
		saida.put("estado", estado);
		saida.put("tentativas_dias", config.tentativas().stream().map(TentativaDaRetomada::aposDias).toList());
		saida.put("enviadas_30_dias", contagem.enviadas());
		saida.put("responderam_30_dias", contagem.responderam());
		return saida;
	}
}
