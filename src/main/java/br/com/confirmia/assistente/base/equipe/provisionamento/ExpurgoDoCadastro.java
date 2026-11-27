package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Optional;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.expurgo.ParteDoExpurgo;

/**
 * A retenção do cadastro (spec C, C2, D19), no expurgo diário: pré-cadastro não verificado some em 48 h (o verificado, em 7 dias: a senha e os aceites já estão no cliente), os códigos 7
 * dias depois de usados ou vencidos e as tentativas em 24 h (as de e-mail enviado e os avisos, que sustentam a cota do mês, em 35 dias). Roda na camada da equipe, fora de qualquer cliente.
 */
@Component
@Order(60)
class ExpurgoDoCadastro implements ParteDoExpurgo {

	private final RepositorioDeCadastro repositorio;
	private final Clock relogio;

	ExpurgoDoCadastro(RepositorioDeCadastro repositorio, Clock relogio) {
		this.repositorio = repositorio;
		this.relogio = relogio;
	}

	@Override
	public Optional<String> expurgar() {
		OffsetDateTime agora = OffsetDateTime.now(relogio);
		int[] apagados = ContextoDoCliente.naCamadaDaEquipe(
				() -> new int[]{repositorio.apagarCadastrosVencidos(agora), repositorio.apagarCodigosVelhos(agora), repositorio.apagarTentativasVelhas(agora)});
		return apagados[0] + apagados[1] + apagados[2] > 0
				? Optional.of("Expurgo: " + apagados[0] + " pré-cadastro(s), " + apagados[1] + " código(s) e " + apagados[2] + " tentativa(s) antigos apagados")
				: Optional.empty();
	}

	@Override
	public String mensagemDeFalha() {
		return "Falha no expurgo diário do cadastro";
	}

	@Override
	public boolean daCamada() {
		return true;
	}
}
