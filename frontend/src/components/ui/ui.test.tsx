import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { describe, expect, it, vi } from 'vitest';

import { Alert } from '@/components/ui/alert';
import { Badge } from '@/components/ui/badge';
import { Button } from '@/components/ui/button';
import {
  Card,
  CardContent,
  CardDescription,
  CardFooter,
  CardHeader,
  CardTitle,
} from '@/components/ui/card';
import { Checkbox } from '@/components/ui/checkbox';
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from '@/components/ui/dialog';
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from '@/components/ui/dropdown-menu';
import { FormField } from '@/components/ui/form-field';
import { Input } from '@/components/ui/input';
import { Label } from '@/components/ui/label';
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '@/components/ui/select';
import { Separator } from '@/components/ui/separator';
import {
  Sheet,
  SheetContent,
  SheetDescription,
  SheetTitle,
  SheetTrigger,
} from '@/components/ui/sheet';
import { Skeleton } from '@/components/ui/skeleton';
import { Switch } from '@/components/ui/switch';
import {
  Table,
  TableBody,
  TableCaption,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '@/components/ui/table';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { Textarea } from '@/components/ui/textarea';
import { Tooltip, TooltipContent, TooltipTrigger } from '@/components/ui/tooltip';
import { renderWithProviders } from '@/test/render';

describe('Button', () => {
  it('calls onClick and defaults to type button', async () => {
    const user = userEvent.setup();
    const onClick = vi.fn();
    render(<Button onClick={onClick}>Save</Button>);
    const button = screen.getByRole('button', { name: 'Save' });
    expect(button).toHaveAttribute('type', 'button');
    await user.click(button);
    expect(onClick).toHaveBeenCalledTimes(1);
  });

  it('shows a busy state and blocks clicks while loading', async () => {
    const user = userEvent.setup();
    const onClick = vi.fn();
    render(
      <Button isLoading loadingLabel="Saving…" onClick={onClick}>
        Save
      </Button>,
    );
    const button = screen.getByRole('button', { name: 'Saving…' });
    expect(button).toBeDisabled();
    expect(button).toHaveAttribute('aria-busy', 'true');
    await user.click(button);
    expect(onClick).not.toHaveBeenCalled();
  });

  it('supports asChild for links', () => {
    render(
      <Button asChild variant="outline">
        <a href="/docs">Docs</a>
      </Button>,
    );
    const link = screen.getByRole('link', { name: 'Docs' });
    expect(link).toHaveAttribute('href', '/docs');
    expect(link.className).toContain('border-border');
  });
});

describe('form primitives', () => {
  it('wires FormField label, hint, error, required marker and counter', () => {
    render(
      <FormField
        label="Customer ID"
        hint="Use the customer UUID."
        error="Customer ID is required."
        required
        counter={{ current: 5, max: 10 }}
      >
        <Input />
      </FormField>,
    );
    const input = screen.getByLabelText(/Customer ID/);
    expect(input).toBeInvalid();
    expect(input).toHaveAttribute('aria-required', 'true');
    const describedBy = input.getAttribute('aria-describedby') ?? '';
    expect(describedBy).toContain('-hint');
    expect(describedBy).toContain('-error');
    expect(screen.getByText('Use the customer UUID.')).toHaveAttribute(
      'id',
      expect.stringContaining('-hint'),
    );
    expect(screen.getByText('Customer ID is required.')).toHaveAttribute(
      'id',
      expect.stringContaining('-error'),
    );
    expect(screen.getByText('5/10')).toBeInTheDocument();
  });

  it('renders an invalid textarea and a label', () => {
    render(
      <div>
        <Label htmlFor="notes">Notes</Label>
        <Textarea id="notes" invalid />
      </div>,
    );
    const textarea = screen.getByLabelText('Notes');
    expect(textarea).toBeInvalid();
    expect(textarea).toHaveAttribute('rows', '4');
  });

  it('toggles checkbox and switch with the keyboard', async () => {
    const user = userEvent.setup();
    render(
      <div>
        <label htmlFor="terms">Accept terms</label>
        <Checkbox id="terms" />
        <Switch aria-label="Auto refresh" />
      </div>,
    );
    const checkbox = screen.getByRole('checkbox', { name: 'Accept terms' });
    expect(checkbox).toHaveAttribute('aria-checked', 'false');
    checkbox.focus();
    await user.keyboard(' ');
    expect(checkbox).toHaveAttribute('aria-checked', 'true');

    const toggle = screen.getByRole('switch', { name: 'Auto refresh' });
    expect(toggle).toHaveAttribute('aria-checked', 'false');
    toggle.focus();
    await user.keyboard(' ');
    expect(toggle).toHaveAttribute('aria-checked', 'true');
  });

  it('selects an option from the Select primitive', async () => {
    const user = userEvent.setup();
    render(
      <Select>
        <SelectTrigger aria-label="Currency">
          <SelectValue placeholder="Select currency" />
        </SelectTrigger>
        <SelectContent>
          <SelectItem value="INR">INR</SelectItem>
          <SelectItem value="USD">USD</SelectItem>
        </SelectContent>
      </Select>,
    );
    const trigger = screen.getByRole('combobox', { name: 'Currency' });
    expect(trigger).toHaveTextContent('Select currency');
    await user.click(trigger);
    const option = await screen.findByRole('option', { name: 'INR' });
    await user.click(option);
    await waitFor(() => expect(trigger).toHaveTextContent('INR'));
  });
});

describe('display primitives', () => {
  it('renders card sections, badges, alerts, separators, skeletons and tables', () => {
    render(
      <div>
        <Card>
          <CardHeader>
            <CardTitle>Card title</CardTitle>
            <CardDescription>Card description</CardDescription>
          </CardHeader>
          <CardContent>Card body</CardContent>
          <CardFooter>Card footer</CardFooter>
        </Card>
        <Badge tone="success">Ready</Badge>
        <Alert tone="info" title="Notice">
          Informational text
        </Alert>
        <Alert tone="danger" title="Error">
          Error text
        </Alert>
        <Separator />
        <Separator orientation="vertical" />
        <Skeleton className="h-4 w-10" />
        <Table>
          <TableCaption>Sample table</TableCaption>
          <TableHeader>
            <TableRow>
              <TableHead>Name</TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            <TableRow>
              <TableCell>Alpha</TableCell>
            </TableRow>
          </TableBody>
        </Table>
      </div>,
    );
    expect(screen.getByRole('heading', { name: 'Card title' })).toBeInTheDocument();
    expect(screen.getByText('Card description')).toBeInTheDocument();
    expect(screen.getByText('Card footer')).toBeInTheDocument();
    expect(screen.getByText('Ready').closest('span')).toHaveClass('text-success');
    const statuses = screen.getAllByRole('status');
    expect(statuses).toHaveLength(1);
    expect(screen.getByRole('alert')).toHaveTextContent('Error text');
    expect(screen.getByRole('table', { name: 'Sample table' })).toBeInTheDocument();
    expect(screen.getByRole('columnheader', { name: 'Name' })).toBeInTheDocument();
    expect(screen.getByRole('cell', { name: 'Alpha' })).toBeInTheDocument();
  });
});

describe('overlay primitives', () => {
  it('opens and closes a Dialog with a labelled title and description', async () => {
    const user = userEvent.setup();
    render(
      <Dialog>
        <DialogTrigger asChild>
          <Button>Open dialog</Button>
        </DialogTrigger>
        <DialogContent>
          <DialogHeader>
            <DialogTitle>Confirm action</DialogTitle>
            <DialogDescription>This is the description.</DialogDescription>
          </DialogHeader>
          <p>Body text</p>
        </DialogContent>
      </Dialog>,
    );
    await user.click(screen.getByRole('button', { name: 'Open dialog' }));
    const dialog = await screen.findByRole('dialog', { name: 'Confirm action' });
    expect(dialog).toHaveTextContent('This is the description.');
    await user.click(screen.getByRole('button', { name: 'Close' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
  });

  it('opens a Sheet on the right and closes it', async () => {
    const user = userEvent.setup();
    render(
      <Sheet>
        <SheetTrigger asChild>
          <Button>Open sheet</Button>
        </SheetTrigger>
        <SheetContent side="right">
          <SheetTitle>Sheet title</SheetTitle>
          <SheetDescription>Sheet description</SheetDescription>
        </SheetContent>
      </Sheet>,
    );
    await user.click(screen.getByRole('button', { name: 'Open sheet' }));
    expect(await screen.findByRole('dialog', { name: 'Sheet title' })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: 'Close menu' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).not.toBeInTheDocument());
  });

  it('opens a dropdown menu and runs an item action', async () => {
    const user = userEvent.setup();
    const onClick = vi.fn();
    render(
      <DropdownMenu>
        <DropdownMenuTrigger asChild>
          <Button>Open menu</Button>
        </DropdownMenuTrigger>
        <DropdownMenuContent>
          <DropdownMenuItem onClick={onClick}>Profile</DropdownMenuItem>
        </DropdownMenuContent>
      </DropdownMenu>,
    );
    await user.click(screen.getByRole('button', { name: 'Open menu' }));
    const item = await screen.findByRole('menuitem', { name: 'Profile' });
    await user.click(item);
    expect(onClick).toHaveBeenCalledTimes(1);
  });

  it('shows tooltip content and switches tabs', async () => {
    const user = userEvent.setup();
    renderWithProviders(
      <div>
        <Tooltip open>
          <TooltipTrigger asChild>
            <Button>Info</Button>
          </TooltipTrigger>
          <TooltipContent>Helpful tip</TooltipContent>
        </Tooltip>
        <Tabs defaultValue="one">
          <TabsList>
            <TabsTrigger value="one">One</TabsTrigger>
            <TabsTrigger value="two">Two</TabsTrigger>
          </TabsList>
          <TabsContent value="one">First panel</TabsContent>
          <TabsContent value="two">Second panel</TabsContent>
        </Tabs>
      </div>,
    );
    expect(await screen.findByRole('tooltip')).toHaveTextContent('Helpful tip');
    expect(screen.getByText('First panel')).toBeInTheDocument();
    await user.click(screen.getByRole('tab', { name: 'Two' }));
    expect(screen.getByText('Second panel')).toBeInTheDocument();
  });
});
