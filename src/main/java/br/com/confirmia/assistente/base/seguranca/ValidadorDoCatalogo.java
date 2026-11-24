package br.com.confirmia.assistente.base.seguranca;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.context.ApplicationContext;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;
import org.springframework.util.ReflectionUtils;
import org.springframework.web.bind.annotation.RequestMapping;

import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes.Rota;

/**
 * O validar(app) do permissoes.py, na subida e em um sentido só (D2 da spec 04): toda rota {@code /api/**} do Java tem de
 * estar no catálogo (ou ser de sessão livre) e declarar a mesma função e nível dele; a que não está derruba a subida e é
 * citada na mensagem. O inverso (rota do catálogo que o Java ainda não tem) não é erro enquanto a migração é parcial.
 * Lê o que cada bean do projeto declara com {@code @RequestMapping} (e derivados), e não só o que o Spring mapeou: uma rota
 * declarada fora do catálogo nunca fica à espera de alguém a ligar.
 */
@Component
class ValidadorDoCatalogo implements SmartInitializingSingleton {

	private static final String PACOTE_DO_PROJETO = "br.com.confirmia.assistente.";

	private final ApplicationContext contexto;

	ValidadorDoCatalogo(ApplicationContext contexto) {
		this.contexto = contexto;
	}

	@Override
	public void afterSingletonsInstantiated() {
		var problemas = new ArrayList<String>();
		for (Rota rota : CatalogoDePermissoes.SO_MASTER_NO_ATENDIMENTO) {
			String[] exigencia = CatalogoDePermissoes.exigencia(rota.metodo(), rota.caminho());
			if (exigencia == null || !exigencia[0].equals("conversas") || !CatalogoDePermissoes.EDITAR.equals(exigencia[1])) {
				problemas.add(rota + " (só do dono no ATENDIMENTO) não está em conversas/editar");
			}
		}
		for (String nome : contexto.getBeanNamesForType(Object.class)) {
			Class<?> tipo = contexto.getType(nome);
			if (tipo == null || !ClassUtils.getUserClass(tipo).getName().startsWith(PACOTE_DO_PROJETO)) {
				continue;
			}
			Class<?> classe = ClassUtils.getUserClass(tipo);
			var daClasse = AnnotatedElementUtils.findMergedAnnotation(classe, RequestMapping.class);
			for (Method metodo : ReflectionUtils.getUniqueDeclaredMethods(classe)) {
				var mapeamento = AnnotatedElementUtils.findMergedAnnotation(metodo, RequestMapping.class);
				if (mapeamento != null) {
					conferirMetodo(problemas, metodo, mapeamento, daClasse);
				}
			}
		}
		if (!problemas.isEmpty()) {
			throw new IllegalStateException("Permissões do painel inconsistentes: " + String.join("; ", problemas));
		}
	}

	private static void conferirMetodo(List<String> problemas, Method metodo, RequestMapping mapeamento,
			RequestMapping daClasse) {
		List<String> prefixos = daClasse == null || daClasse.path().length == 0 ? List.of("") : List.of(daClasse.path());
		List<String> verbos = mapeamento.method().length == 0 ? List.of("QUALQUER")
				: java.util.Arrays.stream(mapeamento.method()).map(Enum::name).toList();
		for (String prefixo : prefixos) {
			for (String caminho : mapeamento.path().length == 0 ? new String[]{""} : mapeamento.path()) {
				String padrao = prefixo + (caminho.isEmpty() || caminho.startsWith("/") ? "" : "/") + caminho;
				if (!padrao.startsWith("/api/") && !padrao.equals("/api")) {
					continue;
				}
				for (String verbo : verbos) {
					conferir(problemas, new Rota(verbo, padrao), metodo);
				}
			}
		}
	}

	private static void conferir(List<String> problemas, Rota rota, Method metodo) {
		boolean semSessao = metodo.isAnnotationPresent(SemSessao.class);
		if (CatalogoDePermissoes.SEM_SESSAO.contains(rota)) {
			if (!semSessao) {
				problemas.add(rota + " é sem sessão no catálogo, mas a rota não está marcada @SemSessao");
			}
			return;
		}
		if (semSessao) {
			// Só o redirect de barra final do FastAPI (redirect_slashes, @RedirectDeBarra) vem antes de qualquer dependência e fica fora do catálogo
			if (!(rota.caminho().endsWith("/") && metodo.isAnnotationPresent(RedirectDeBarra.class))) {
				problemas.add(rota + " está marcada @SemSessao, mas não está em SEM_SESSAO (permissoes.py)");
			}
			return;
		}
		String[] exigencia = CatalogoDePermissoes.exigencia(rota.metodo(), rota.caminho());
		if (exigencia == null) {
			problemas.add(rota + " não está no catálogo de permissões (permissoes.py)");
			return;
		}
		ExigePermissao declarada = metodo.getAnnotation(ExigePermissao.class);
		if (declarada == null) {
			problemas.add(rota + " não passa pela conferência de permissão (falta @ExigePermissao)");
		}
		else if (!declarada.funcao().equals(exigencia[0])
				|| (exigencia[1] != null && !declarada.nivel().equals(exigencia[1]))) {
			problemas.add(rota + " declara " + declarada.funcao() + "/" + declarada.nivel() + ", e o catálogo diz "
					+ exigencia[0] + "/" + exigencia[1]);
		}
	}
}
