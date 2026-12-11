import { notFound } from 'next/navigation';
import { pageTitle } from '@/lib/pageTitle';

export const generateMetadata = pageTitle('notFound');

// Ловит все несуществующие адреса, чтобы показать нашу страницу 404
export default function UnknownPage() {
  notFound();
}
