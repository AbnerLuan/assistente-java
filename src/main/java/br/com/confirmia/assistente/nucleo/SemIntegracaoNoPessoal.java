package br.com.confirmia.assistente.nucleo;

import java.util.Map;

import org.springframework.context.annotation.Conditional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * No PESSOAL o módulo do atendimento nem é registrado: as duas rotas da integração técnica (spec 13b, D10) dão o 404 {@code Not Found} do
 * {@link SoNoAtendimento} antes do token e da permissão, mesmo para o dono e mesmo com a função gravada no banco. Nenhum bean do pacote
 * {@code atendimento} existe no PESSOAL; este fica em {@code nucleo} como o {@link SemCallbackNoPessoal}.
 */
@RestController
@Conditional(SoNoPerfil.Pessoal.class)
class SemIntegracaoNoPessoal {

	@GetMapping("/api/atendimento/integracao")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_integracao", nivel = "ver")
	Map<String, Object> integracao() {
		throw new IllegalStateException("o interceptor responde 404 antes");
	}

	@PostMapping("/api/atendimento/integracao/testar")
	@SoNoAtendimento
	@ExigePermissao(funcao = "atendimento_integracao", nivel = "editar")
	Map<String, Object> testar() {
		throw new IllegalStateException("o interceptor responde 404 antes");
	}
}
